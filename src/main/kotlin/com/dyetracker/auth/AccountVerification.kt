package com.dyetracker.auth

import com.dyetracker.DyeTrackerMod
import com.dyetracker.api.ApiClient
import com.dyetracker.config.ConfigManager
import com.dyetracker.config.ModConfig
import com.dyetracker.dyeprogress.DyeProgressStore
import net.minecraft.client.Minecraft
import net.minecraft.client.User
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * Handles account verification via Mojang session server.
 *
 * The verification flow:
 * 1. Call backend /start-verify with link code -> get serverId
 * 2. Call Mojang joinServer with session token and serverId
 * 3. Call backend /complete-verify -> backend calls Mojang hasJoined
 * 4. Save auth token to config on success
 *
 * [LoginRenewer] runs the same flow with a link code the mod asks for itself.
 */
object AccountVerification {

    /**
     * Result of the verification process.
     */
    data class VerificationResult(
        val success: Boolean,
        val message: String,
        val uuid: String? = null,
        val username: String? = null
    )

    // Dedicated executor to avoid ForkJoinPool issues with Minecraft's classloading/SSL
    private val verifyExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "DyeTracker-Verify").apply { isDaemon = true }
    }

    /**
     * Verify account ownership using a link code and save the login. Works while already linked
     * too: it replaces the saved login, and a failure leaves that one as it was.
     * Runs asynchronously to avoid blocking the main thread.
     */
    fun verifyAccount(linkCode: String): CompletableFuture<VerificationResult> {
        // Capture session info on main thread (must be done before async to avoid classloader issues)
        val user = Minecraft.getInstance().user

        return CompletableFuture.supplyAsync({
            try {
                when (val result = prove(linkCode, user)) {
                    is LoginResult.Failed -> VerificationResult(success = false, message = result.message)
                    is LoginResult.Ok -> {
                        saveLinked(result.login)
                        VerificationResult(
                            success = true,
                            message = "Account linked successfully!",
                            uuid = result.login.uuid,
                            username = result.login.username
                        )
                    }
                }
            } catch (e: Exception) {
                DyeTrackerMod.error("Verification failed", e)
                VerificationResult(
                    success = false,
                    message = "Verification error: ${e.message}"
                )
            }
        }, verifyExecutor)
    }

    /**
     * Get a new login for the account [current] is linked to, with a link code the mod asks for
     * itself (PBI 94). Refuses when the player is in game on another account. Blocks; never throws.
     */
    fun proveAgain(current: SyncLogin): LoginResult {
        return try {
            val user = Minecraft.getInstance().user
            if (!sameUuid(user.profileId?.toString().orEmpty(), current.uuid)) {
                return LoginResult.Failed(
                    "you're playing as ${user.name}, but ${current.username} is linked",
                    advice = "Play as ${current.username}, or link this account with a code from the website.",
                )
            }
            when (val code = ApiClient.createLinkCode()) {
                is ApiClient.ApiResult.Error -> LoginResult.Failed(code.message)
                is ApiClient.ApiResult.Success -> prove(code.data.code, user)
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("Login renewal failed", e)
            LoginResult.Failed("Renewal error: ${e.message}")
        }
    }

    /** Save [renewed] over [current], unless the player unlinked or linked again meanwhile. */
    fun replaceLogin(current: SyncLogin, renewed: SyncLogin): Boolean {
        var replaced = false
        ConfigManager.update { config ->
            val updated = config.withRenewed(current, renewed)
            replaced = updated != null
            updated ?: config
        }
        return replaced
    }

    /**
     * Prove to the backend, through Mojang, that the player owns [user]'s account, and return the
     * login it gives for [linkCode]. Saves nothing. The code and the challenge are never logged:
     * for a few minutes the code is enough to fetch the login.
     */
    private fun prove(linkCode: String, user: User): LoginResult {
        val username = user.name
        val uuid = user.profileId
        DyeTrackerMod.info("[1/4] Verifying {} against {}", username, ConfigManager.config.apiUrl)

        if (uuid == null) {
            DyeTrackerMod.error("[1/4] Session UUID is null - are you logged in?")
            return LoginResult.Failed("Not logged in - session UUID is null")
        }

        // Step 1: Get serverId challenge from backend
        val serverId = when (val started = ApiClient.startVerify(linkCode)) {
            is ApiClient.ApiResult.Error -> return LoginResult.Failed(started.message)
            is ApiClient.ApiResult.Success -> started.data.serverId
        }

        // Step 2: Call Mojang joinServer directly via HTTP (bypasses sessionService mapping issues)
        try {
            val joinBody = """{"accessToken":"${user.accessToken}","selectedProfile":"${uuid.toString().replace("-", "")}","serverId":"$serverId"}"""

            val request = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create("https://sessionserver.mojang.com/session/minecraft/join"))
                .header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(joinBody))
                .timeout(java.time.Duration.ofSeconds(15))
                .build()

            val httpClient = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(10))
                .build()

            val response = httpClient.send(request, java.net.http.HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("[2/4] Mojang response status: {}", response.statusCode())

            if (response.statusCode() != 204) {
                DyeTrackerMod.error("[2/4] Mojang joinServer failed: {} - {}", response.statusCode(), response.body())
                return LoginResult.Failed("Mojang auth failed (${response.statusCode()}) - try restarting Minecraft")
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("[2/4] Mojang joinServer error: {} - {}", e.javaClass.simpleName, e.message)
            return LoginResult.Failed("Mojang connection error: ${e.message}")
        }

        // Step 3: Complete verification with backend
        val verified = when (val completed = ApiClient.completeVerify(linkCode, username)) {
            is ApiClient.ApiResult.Error -> return LoginResult.Failed(completed.message)
            is ApiClient.ApiResult.Success -> completed.data
        }
        DyeTrackerMod.info("[3/4] Backend verified! UUID: {}", verified.uuid)

        // Step 4: Verify the token works by calling /auth/me
        val me = ApiClient.getMe(verified.token)
        if (me is ApiClient.ApiResult.Error) {
            return LoginResult.Failed("Token verification failed: ${me.message}")
        }
        DyeTrackerMod.info("[4/4] Account verification successful for {}", verified.username)

        return LoginResult.Ok(SyncLogin(verified.uuid, verified.username, verified.token))
    }

    /** Save a newly linked [login], dropping the last account's volatile progress when it was another one. */
    private fun saveLinked(login: SyncLogin) {
        var switched = false
        ConfigManager.update { config ->
            switched = config.linkedUuid.isNotEmpty() && !sameUuid(config.linkedUuid, login.uuid)
            config.withLogin(login)
        }
        if (switched) DyeProgressStore.clear()
    }

    /**
     * Check if the current account is already linked.
     */
    fun isLinked(): Boolean = ConfigManager.config.isLinked()

    /**
     * Unlink the current account.
     */
    fun unlink() {
        ConfigManager.update { config ->
            config.copy(
                linkedUuid = "",
                linkedUsername = "",
                authToken = ""
            )
        }
        // Drop volatile per-account dye progress so widgets don't show the old account's stale
        // values after unlinking. Placements remain in config; the next poll refills them under the
        // in-game name (PlayerIdentity.hudUsername).
        DyeProgressStore.clear()
        DyeTrackerMod.info("Account unlinked")
    }
}

/** This config linked with [login]. */
internal fun ModConfig.withLogin(login: SyncLogin): ModConfig =
    copy(linkedUuid = login.uuid, linkedUsername = login.username, authToken = login.token)

/** This config with [renewed] in place of [current], or `null` when [current] is no longer its login. */
internal fun ModConfig.withRenewed(current: SyncLogin, renewed: SyncLogin): ModConfig? =
    if (linkedUuid == current.uuid && authToken == current.token) withLogin(renewed) else null
