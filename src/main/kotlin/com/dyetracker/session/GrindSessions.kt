package com.dyetracker.session

import com.dyetracker.DyeTrackerMod
import com.dyetracker.api.ApiClient
import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionStartRequest
import com.dyetracker.auth.PlayerIdentity
import com.dyetracker.config.ConfigManager
import com.dyetracker.data.RngDataStore
import com.dyetracker.menu.MenuData
import com.dyetracker.sync.SyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import java.net.HttpURLConnection
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The player's grind session (PBI 89): start, replace, stop and status for
 * `/dyetracker session` and the menu's Sessions tab, which also refreshes it. Linked players only,
 * one session at a time. Network calls run on an IO scope, one flow at a time, and every chat reply
 * is posted to the client thread.
 *
 * [current] is the session last seen from the API, in memory only, held in [currentSession] with the
 * mod's own counters when it arrived, for the HUD's live counters.
 */
object GrindSessions {

    /**
     * [current] and the mod's counters when it arrived, written as one value. Read it once to get a
     * detail and its counters together.
     */
    @Volatile
    var currentSession: CurrentSession? = null
        private set

    /**
     * The session last seen from the API (running, or the one just stopped), or null. Setting it
     * pairs it with the mod's counters now in [currentSession] ([withDetail]); setting the detail it
     * already holds keeps its counters. Every writer runs as a flow ([locked]), so writes never race.
     */
    var current: SessionDetail?
        get() = currentSession?.detail
        set(value) {
            currentSession = withDetail(currentSession, value) { flattenRngCounters(RngDataStore.getData()) }
        }

    private const val LINK_PROMPT = "Link your account to use sessions: /dyetracker link"
    private const val NO_SESSION_TEXT = "No session is running."
    private const val ALREADY_ENDED_TEXT = "That session already ended."
    private const val START_FAILED_PREFIX = "Couldn't start a session: "
    private const val STOP_FAILED_PREFIX = "Couldn't stop the session: "
    private const val LOAD_FAILED_PREFIX = "Couldn't load the session: "
    private const val NO_PROFILE_TEXT = "no SkyBlock profile found."
    private const val REPLACE_LINK_TEXT = "[End it and start a new one]"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One flow at a time, so a replace's stop and start never interleave with another command. */
    private val flowLock = Mutex()

    /** Start a session with the [focus] dye ids; a running session gets a replace prompt. */
    fun start(focus: List<String>, feedback: (Component) -> Unit) {
        launchFlow("start", feedback) { startFlow(focus, feedback) }
    }

    /** End the running session (if any), then start one with the [focus] dye ids. */
    fun replace(focus: List<String>, feedback: (Component) -> Unit) {
        launchFlow("replace", feedback) {
            if (stopFlow(feedback)) startFlow(focus, feedback)
        }
    }

    /** End the running session and print its summary. */
    fun stop(feedback: (Component) -> Unit) {
        launchFlow("stop", feedback) { stopFlow(feedback) }
    }

    /** Print the running session's summary. */
    fun status(feedback: (Component) -> Unit) {
        launchFlow("status", feedback) { statusFlow(feedback) }
    }

    /**
     * Load the running session into [current] without a tick, for the menu's Sessions tab; with none
     * running, [current] is cleared. Says nothing in chat: an unlinked player gets no prompt, and a
     * failure is logged and keeps [current].
     */
    fun refresh() {
        launchFlow("refresh", feedback = {}) { refreshFlow() }
    }

    /** Prompt an unlinked player to link; otherwise run [flow] off the client thread. */
    private fun launchFlow(action: String, feedback: (Component) -> Unit, flow: () -> Unit) {
        if (!ConfigManager.config.isLinked()) {
            post(feedback, red(LINK_PROMPT))
            return
        }
        scope.launch {
            try {
                flowLock.withLock { flow() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DyeTrackerMod.warn("Session {} failed: {}", action, e.message ?: e.javaClass.simpleName)
                post(feedback, red("Session $action failed: ${e.message ?: e.javaClass.simpleName}"))
            }
        }
    }

    private fun startFlow(focus: List<String>, feedback: (Component) -> Unit) {
        val profiles = when (val result = ApiClient.fetchProfiles(PlayerIdentity.hudUsername())) {
            is ApiClient.ApiResult.Error -> {
                post(feedback, red("$START_FAILED_PREFIX${result.message}"))
                return
            }
            is ApiClient.ApiResult.Success -> result.data.profiles
        }
        val profile = MenuData.selectProfile(profiles) ?: run {
            post(feedback, red("$START_FAILED_PREFIX$NO_PROFILE_TEXT"))
            return
        }
        flushSync()
        when (val result = ApiClient.startSession(SessionStartRequest(profile.id, profile.cuteName, focus))) {
            is ApiClient.ApiResult.Success -> {
                current = result.data
                SessionTicker.onStarted()
                post(feedback, Component.literal(sessionStartedText(profile.cuteName, focus)).withStyle(ChatFormatting.GREEN))
            }
            is ApiClient.ApiResult.Error ->
                if (result.statusCode == HttpURLConnection.HTTP_CONFLICT && result.code == SESSION_OPEN_CODE) {
                    promptReplace(focus, feedback)
                } else {
                    post(feedback, red("$START_FAILED_PREFIX${result.message}"))
                }
        }
    }

    /**
     * A start found a running session: show how long it has run and a click to replace it. The
     * session is ticked if nothing ticks it yet ([SessionTicker.ensureTicking]).
     */
    private fun promptReplace(focus: List<String>, feedback: (Component) -> Unit) {
        val running = when (val result = ApiClient.fetchCurrentSession()) {
            is ApiClient.ApiResult.Success -> result.data.session.also {
                current = it
                SessionTicker.ensureTicking()
            }
            is ApiClient.ApiResult.Error -> null
        }
        val command = sessionReplaceCommand(focus)
        val message = Component.literal(sessionRunningText(running?.durationMs) + " ").withStyle(ChatFormatting.YELLOW)
            .append(
                Component.literal(REPLACE_LINK_TEXT).withStyle { style ->
                    style.withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(ClickEvent.RunCommand(command))
                        .withHoverEvent(HoverEvent.ShowText(Component.literal(command)))
                },
            )
        post(feedback, message)
    }

    /**
     * End the running session and print its summary. Returns whether no session is left running
     * (stopped, none, or already ended), so a replace can go on to start; false on an error.
     */
    private fun stopFlow(feedback: (Component) -> Unit): Boolean {
        val session = current ?: when (val result = ApiClient.fetchCurrentSession()) {
            is ApiClient.ApiResult.Error -> {
                post(feedback, red("$LOAD_FAILED_PREFIX${result.message}"))
                return false
            }
            is ApiClient.ApiResult.Success -> result.data.session
        }
        if (session == null) {
            post(feedback, gray(NO_SESSION_TEXT))
            return true
        }
        flushSync()
        return when (val result = ApiClient.stopSession(session.id)) {
            is ApiClient.ApiResult.Success -> {
                current = result.data
                SessionTicker.onStopped(result.data.id)
                postSummary(result.data, feedback)
                true
            }
            is ApiClient.ApiResult.Error ->
                if (sessionGone(result)) {
                    current = null
                    post(feedback, gray(ALREADY_ENDED_TEXT))
                    true
                } else {
                    post(feedback, red("$STOP_FAILED_PREFIX${result.message}"))
                    false
                }
        }
    }

    private fun statusFlow(feedback: (Component) -> Unit) {
        when (val result = ApiClient.fetchCurrentSession()) {
            is ApiClient.ApiResult.Error -> post(feedback, red("$LOAD_FAILED_PREFIX${result.message}"))
            is ApiClient.ApiResult.Success -> {
                val session = result.data.session
                current = session
                SessionTicker.ensureTicking()
                if (session == null) post(feedback, gray(NO_SESSION_TEXT)) else postSummary(session, feedback)
            }
        }
    }

    /**
     * [current] as the API has it now; the same session at the same snapshot keeps its counters
     * ([refreshedDetail]). A running one is ticked if nothing ticks it yet ([SessionTicker.ensureTicking]).
     */
    private fun refreshFlow() {
        when (val result = ApiClient.fetchCurrentSession()) {
            is ApiClient.ApiResult.Error -> DyeTrackerMod.warn("Session refresh failed: {}", result.message)
            is ApiClient.ApiResult.Success -> {
                current = refreshedDetail(current, result.data.session)
                SessionTicker.ensureTicking()
            }
        }
    }

    /**
     * Run [block] as one flow, so [SessionTicker]'s tick, disconnect stop, settle and resume never
     * interleave with a command's flow or with each other.
     */
    internal suspend fun <T> locked(block: () -> T): T = flowLock.withLock { block() }

    /**
     * Push the RNG data before a start, stop or tick so the session's snapshot is current. A
     * failure or a timeout after [SESSION_SYNC_FLUSH_TIMEOUT_MS] is logged and ignored.
     */
    internal fun flushSync() {
        try {
            SyncManager.syncNow(RngDataStore.getData()).get(SESSION_SYNC_FLUSH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            DyeTrackerMod.warn("Session sync flush timed out after {}ms", SESSION_SYNC_FLUSH_TIMEOUT_MS)
        } catch (e: ExecutionException) {
            DyeTrackerMod.warn("Session sync flush failed: {}", e.cause?.message ?: e.message)
        }
    }

    private fun postSummary(detail: SessionDetail, feedback: (Component) -> Unit) {
        val lines = sessionSummaryLines(detail)
        post(feedback, Component.literal(lines.first()).withStyle(ChatFormatting.GOLD))
        lines.drop(1).forEach { post(feedback, Component.literal(it).withStyle(ChatFormatting.WHITE)) }
    }

    private fun red(text: String): Component = Component.literal(text).withStyle(ChatFormatting.RED)

    private fun gray(text: String): Component = Component.literal(text).withStyle(ChatFormatting.GRAY)

    /** Hand [message] to [feedback] on the client thread. */
    private fun post(feedback: (Component) -> Unit, message: Component) {
        Minecraft.getInstance().execute { feedback(message) }
    }
}
