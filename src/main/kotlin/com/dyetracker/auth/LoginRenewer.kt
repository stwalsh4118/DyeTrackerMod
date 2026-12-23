package com.dyetracker.auth

import com.dyetracker.DyeTrackerMod
import com.dyetracker.config.ConfigManager
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The shortest wait between two automatic tries, so a renewal that can't work isn't tried on every request. */
private const val AUTO_RETRY_MS = 60_000L

/** What came of trying to prove or renew a login. */
sealed interface LoginResult {
    data class Ok(val login: SyncLogin) : LoginResult

    /** It failed because of [message]; [advice] is what the player can do about it. */
    data class Failed(val message: String, val advice: String = "Try /dyetracker renew.") : LoginResult
}

/**
 * Keeps the mod's sync login working without the player linking again (PBI 94): it is renewed
 * shortly before it runs out, and also after, by proving the Minecraft account again.
 *
 * Everything here but [timeLeftText] can block on the network, so never call it on the client thread.
 *
 * @param login the saved login, or `null` while unlinked.
 * @param prove gets a new login for the same account as the given one.
 * @param replace saves the second login if the first is still the saved one; whether it did.
 * @param onLapsed told why when the login no longer works and couldn't be renewed automatically.
 */
class LoginRenewer(
    private val login: () -> SyncLogin?,
    private val prove: (SyncLogin) -> LoginResult,
    private val replace: (SyncLogin, SyncLogin) -> Boolean,
    private val onLapsed: (LoginResult.Failed) -> Unit,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    /** When the last automatic try began; `null` before the first. Guarded by [lock]. */
    private var lastAutoTryMs: Long? = null

    /** The token the last renewal failed for and why; `null` after one that worked. */
    @Volatile
    private var failure: Pair<String, LoginResult.Failed>? = null

    /** Renew the login if it has run out or is about to. */
    fun renewIfDue() {
        if (!isDue()) return
        synchronized(lock) {
            // Another thread may have renewed it while this one waited.
            if (!isDue()) return
            val current = login() ?: return
            tryAutomatically(current, lapsed = isExpired(tokenExpiryMs(current.token), nowMs()))
        }
    }

    /**
     * Send a request with the saved login's token, or return `null` while unlinked. The login is
     * renewed first when it is due. A response that was [refused] is sent once more if that gets
     * another token.
     */
    fun <T> sendWithLogin(refused: (T) -> Boolean, send: (String) -> T): T? {
        renewIfDue()
        val token = login()?.token ?: return null
        val response = send(token)
        if (!refused(response) || !renewRefused(token)) return response
        return login()?.let { send(it.token) } ?: response
    }

    /** The server refused [token]: renew it. Whether there is now another token to try instead. */
    fun renewRefused(token: String): Boolean = synchronized(lock) {
        val current = login() ?: return false
        current.token != token || tryAutomatically(current, lapsed = true)
    }

    /** Renew the login now because the player asked. */
    fun renewNow(): LoginResult = synchronized(lock) {
        val current = login() ?: return LoginResult.Failed("Account not linked")
        renew(current)
    }

    /** Why the saved login's last renewal failed, or `null`. */
    fun lastFailure(): LoginResult.Failed? = failure?.takeIf { it.first == login()?.token }?.second

    /** The saved login's [syncLoginText], or `null` while unlinked. */
    fun timeLeftText(): String? = login()?.let { syncLoginText(tokenExpiryMs(it.token), nowMs(), lastFailure() != null) }

    private fun isDue(): Boolean = login()?.let { renewalDue(tokenExpiryMs(it.token), nowMs()) } ?: false

    private fun tryAutomatically(current: SyncLogin, lapsed: Boolean): Boolean {
        val now = nowMs()
        lastAutoTryMs?.let { if (now - it in 0 until AUTO_RETRY_MS) return false }
        lastAutoTryMs = now
        return when (val result = renew(current)) {
            is LoginResult.Ok -> true
            is LoginResult.Failed -> {
                val saved = login()
                // Unlinked, or linked again, while this one ran: nothing lapsed.
                if (saved?.token != current.token) return saved != null
                if (lapsed) onLapsed(result)
                false
            }
        }
    }

    private fun renew(current: SyncLogin): LoginResult {
        val proved = prove(current)
        val result = if (proved is LoginResult.Ok && !replace(current, proved.login)) {
            LoginResult.Failed("The linked account changed meanwhile")
        } else {
            proved
        }
        failure = (result as? LoginResult.Failed)?.let { current.token to it }
        return result
    }

    companion object {
        /**
         * How long after joining a server the login is checked, letting the join's own requests go first.
         */
        private const val JOIN_CHECK_DELAY_SECONDS = 15L

        private val executor = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "DyeTracker-Renew").apply { isDaemon = true }
        }

        /** Whether the player was told that the login lapsed, once per game run. Client thread only. */
        private var toldLapsed = false

        /** The renewer of the login saved in the config. */
        val default = LoginRenewer(
            login = {
                ConfigManager.config.takeIf { it.isLinked() }
                    ?.let { SyncLogin(it.linkedUuid, it.linkedUsername, it.authToken) }
            },
            prove = AccountVerification::proveAgain,
            replace = AccountVerification::replaceLogin,
            onLapsed = ::tellLapsed,
        )

        /** Check the login shortly after each server join, so it is renewed even without a sync. */
        fun register() {
            ClientPlayConnectionEvents.JOIN.register { _, _, _ ->
                executor.schedule({ renewQuietly() }, JOIN_CHECK_DELAY_SECONDS, TimeUnit.SECONDS)
            }
        }

        /** [LoginRenewer.renewNow] off the client thread. */
        fun renewNowAsync(): CompletableFuture<LoginResult> =
            CompletableFuture.supplyAsync({ default.renewNow() }, executor)

        private fun renewQuietly() {
            try {
                default.renewIfDue()
            } catch (e: Exception) {
                DyeTrackerMod.error("Login check failed", e)
            }
        }

        private fun tellLapsed(failed: LoginResult.Failed) {
            val client = Minecraft.getInstance()
            client.execute {
                val player = client.player ?: return@execute
                if (toldLapsed) return@execute
                toldLapsed = true
                player.sendSystemMessage(
                    Component.literal(DyeTrackerMod.CHAT_PREFIX).withStyle(ChatFormatting.LIGHT_PURPLE)
                        .append(
                            Component.literal(
                                " Syncing is paused: your login ran out and couldn't renew (${failed.message}). " +
                                    failed.advice
                            ).withStyle(ChatFormatting.YELLOW),
                        ),
                )
            }
        }
    }
}
