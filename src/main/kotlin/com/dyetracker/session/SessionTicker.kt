package com.dyetracker.session

import com.dyetracker.DyeTrackerMod
import com.dyetracker.api.ApiClient
import com.dyetracker.api.ApiClient.ApiResult
import com.dyetracker.api.SessionDetail
import com.dyetracker.config.ConfigManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * Runs the player's grind session (PBI 89) without commands. While connected to a server (any
 * server) it ticks the running session every [SESSION_TICK_INTERVAL_MS]; on join it picks up a
 * running session; [SESSION_DISCONNECT_GRACE_MS] after leaving it stops the session at the
 * disconnect time; [SESSION_SETTLE_DELAY_MS] after a manual stop it settles the session once.
 * Closing the game does nothing: the API closes a session with no tick as stale.
 *
 * Every API call runs as a [GrindSessions.locked] flow, so it never interleaves with a command.
 * Nothing here is persisted: a restart forgets the disconnect time.
 */
object SessionTicker {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Guards [disconnectAtMs] and the jobs: JOIN runs on the client thread, DISCONNECT can fire on
     * the Netty event loop, and [onStarted] and [ensureTicking] run on [GrindSessions]' scope.
     */
    private val lock = Any()

    /** Whether the player is on a server, between a JOIN and a DISCONNECT. Read by the tick loop. */
    @Volatile
    private var connected = false

    /** When the player last left a server, until the next join. */
    private var disconnectAtMs: Long? = null

    /** The tick loop, while a running session is ticked. */
    private var tickJob: Job? = null

    /** The stop waiting out the grace after a disconnect. */
    private var disconnectStopJob: Job? = null

    /** Registers the join and disconnect hooks. */
    fun register() {
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> onJoin() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> onDisconnect() }
        DyeTrackerMod.info("SessionTicker registered")
    }

    /** A session just started: tick it every interval. */
    fun onStarted() {
        synchronized(lock) { startLoop(tickFirst = false) }
    }

    /**
     * [GrindSessions.current] was set outside a start or resume (status, a refresh, a replace
     * prompt): while connected with no loop running, a running session is ticked at once and then
     * every interval ([shouldStartTicking]). A tick soon after the last one changes nothing in the
     * API. Safe to call holding [GrindSessions]' flow lock; never take that lock under [lock].
     */
    fun ensureTicking() {
        synchronized(lock) {
            if (shouldStartTicking(connected, tickJob?.isActive == true, GrindSessions.current?.status)) {
                startLoop(tickFirst = true)
            }
        }
    }

    /**
     * Session [id] was stopped by hand: settle it once after [SESSION_SETTLE_DELAY_MS]. Each stop
     * settles on its own; an error leaves the stop's snapshot as it is.
     */
    fun onStopped(id: Long) {
        scope.launch {
            delay(SESSION_SETTLE_DELAY_MS)
            GrindSessions.locked {
                val result = ApiClient.settleSession(id)
                if (result is ApiResult.Success && GrindSessions.current?.id == id) GrindSessions.current = result.data
            }
        }
    }

    /**
     * Back on a server: a rejoin inside the grace ticks at once and goes on ticking; otherwise a
     * linked player's running session is resumed. A join while the loop already runs (a server
     * switch with no disconnect) changes nothing.
     */
    private fun onJoin() {
        synchronized(lock) {
            connected = true
            disconnectStopJob?.cancel()
            disconnectStopJob = null
            val withinGrace = rejoinWithinGrace(disconnectAtMs, System.currentTimeMillis())
            disconnectAtMs = null
            if (withinGrace && running() != null) {
                startLoop(tickFirst = true)
                return
            }
            if (tickJob?.isActive == true) return
        }
        if (ConfigManager.config.isLinked()) resume()
    }

    /** Left the server: stop ticking and, with a session running, stop it once the grace is out. */
    private fun onDisconnect() {
        val nowMs = System.currentTimeMillis()
        synchronized(lock) {
            connected = false
            tickJob?.cancel()
            tickJob = null
            disconnectAtMs = nowMs
            val session = running() ?: return
            disconnectStopJob?.cancel()
            disconnectStopJob = scope.launch {
                delay(SESSION_DISCONNECT_GRACE_MS)
                GrindSessions.locked {
                    val result = ApiClient.stopSessionDisconnected(session.id, nowMs)
                    if (result is ApiResult.Success || (result is ApiResult.Error && sessionGone(result))) {
                        GrindSessions.current = null
                    }
                }
            }
        }
    }

    /**
     * Pick up the player's running session from the API, say so in chat and tick it. With none
     * running, a running [GrindSessions.current] left from before is dropped.
     */
    private fun resume() {
        scope.launch {
            val resumed = GrindSessions.locked {
                when (val result = ApiClient.fetchCurrentSession()) {
                    is ApiResult.Error -> null
                    is ApiResult.Success -> {
                        val session = result.data.session?.takeIf { it.status == SESSION_STATUS_RUNNING }
                        if (session != null) {
                            GrindSessions.current = session
                        } else if (running() != null) {
                            GrindSessions.current = null
                        }
                        session
                    }
                }
            } ?: return@launch
            postResumed(resumed.durationMs)
            synchronized(lock) { startLoop(tickFirst = false) }
        }
    }

    /**
     * Replace the tick loop with one that ticks (at once with [tickFirst]) and then every
     * [SESSION_TICK_INTERVAL_MS] while connected with a running session. Call under [lock].
     */
    private fun startLoop(tickFirst: Boolean) {
        tickJob?.cancel()
        tickJob = scope.launch {
            if (tickFirst) tick()
            while (shouldTick()) {
                delay(SESSION_TICK_INTERVAL_MS)
                if (shouldTick()) tick()
            }
        }
    }

    private fun shouldTick(): Boolean = connected && running() != null

    /** [GrindSessions.current] while it runs, else null. */
    private fun running(): SessionDetail? = GrindSessions.current?.takeIf { it.status == SESSION_STATUS_RUNNING }

    /** Flush the RNG sync, tick the running session and keep what [afterTick] leaves. */
    private suspend fun tick() {
        GrindSessions.locked {
            val session = running() ?: return@locked
            GrindSessions.flushSync()
            GrindSessions.current = afterTick(ApiClient.tickSession(session.id), session)
        }
    }

    /** Print `Resumed your session (<duration>).` to the player's chat, on the client thread. */
    private fun postResumed(durationMs: Long) {
        val client = Minecraft.getInstance()
        client.execute {
            client.player?.sendSystemMessage(
                Component.literal(DyeTrackerMod.CHAT_PREFIX).withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(
                        Component.literal(" Resumed your session (${formatDuration(durationMs)}).")
                            .withStyle(ChatFormatting.GREEN),
                    ),
            )
        }
    }
}
