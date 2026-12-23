package com.dyetracker.rotation

import com.dyetracker.DyeTrackerMod
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.client.resources.sounds.SoundInstance
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvent

private const val TENSION_VOLUME = 0.6f
private const val HIT_VOLUME = 0.9f
private const val TICK_VOLUME = 0.35f
private const val HEARTBEAT_VOLUME = 0.7f

/** Ticks rise from this pitch by this much as the reel nearest its end slows down. */
private const val TICK_LOW_PITCH = 0.7f
private const val TICK_PITCH_RISE = 0.8f

/** The mod's own sounds, by their key in `sounds.json`. Not registered: only this client plays them. */
private fun sound(key: String): SoundEvent =
    SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(DyeTrackerMod.MOD_ID, "reveal.$key"))

private val TENSION = sound("tension")
private val TICK = sound("tick")
private val HEARTBEAT = sound("heartbeat")
private val FIRST_HIT = sound("hit_1")
private val NEXT_HIT = sound("hit_2")
private val WANTED_HIT = sound("hit_wanted")
private val TOP_HIT = sound("hit_top")
private val JACKPOT_HIT = sound("hit_jackpot")

/**
 * The sounds of one reveal (PBI 95): a tension track timed to the reels, ticks and heartbeats, and a
 * hit per landing. They follow the game's UI volume. Client thread only.
 */
class RevealSounds(private val timeline: RevealTimeline) {

    private var started = false
    private var tension: SoundInstance? = null

    /** The hits so far; the long ones are still ringing when the player leaves. */
    private val hits = mutableListOf<SoundInstance>()

    /** Plays what happened between two frames. */
    fun play(fromMs: Long, toMs: Long) {
        if (!started) {
            started = true
            tension = start(TENSION, 1f, TENSION_VOLUME)
        }
        val stopped = timeline.stoppedBetween(fromMs, toMs)
        if (stopped != null) {
            if (stopped === timeline.reels.last()) stopTension()
            hits += start(hitSound(stopped), 1f, HIT_VOLUME)
            return
        }
        if (timeline.ticked(fromMs, toMs)) {
            val next = timeline.reels.first { !it.stopped(fromMs) }
            val progress = (toMs.toFloat() / next.stopMs).coerceAtMost(1f)
            start(TICK, TICK_LOW_PITCH + TICK_PITCH_RISE * progress, TICK_VOLUME)
        }
        if (heartbeatBetween(timeline.reels, fromMs, toMs)) start(HEARTBEAT, 1f, HEARTBEAT_VOLUME)
    }

    /** The player left the menu: nothing of the reveal plays on. */
    fun stop() {
        stopTension()
        hits.forEach(Minecraft.getInstance().soundManager::stop)
        hits.clear()
    }

    private fun stopTension() {
        tension?.let(Minecraft.getInstance().soundManager::stop)
        tension = null
    }

    private fun hitSound(reel: RevealReel): SoundEvent = when (reel.prize.hit) {
        RevealHit.NORMAL -> if (reel === timeline.reels.first()) FIRST_HIT else NEXT_HIT
        RevealHit.WANTED -> WANTED_HIT
        RevealHit.TOP -> TOP_HIT
        RevealHit.JACKPOT -> JACKPOT_HIT
    }

    private fun start(sound: SoundEvent, pitch: Float, volume: Float): SoundInstance =
        SimpleSoundInstance.forUI(sound, pitch, volume).also { Minecraft.getInstance().soundManager.play(it) }
}
