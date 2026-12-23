package com.dyetracker.rotation

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/*
 * The rotation reveal's movement and particles (PBI 95): how everything slides in, builds up to a
 * stop and lands. Pure functions of time, so nothing depends on the frame rate.
 */

private const val MS_PER_SECOND = 1_000f

/** Each strip slides in from the side for this long, the next one starting this much later. */
private const val INTRO_MS = 450f
private const val INTRO_STAGGER_MS = 110L

/** How far something easing out overshoots before it settles. */
private const val OVERSHOOT = 1.70158f

/** Before a reel stops, the tension on it builds for this long; longer for a 3x dye. */
private const val TENSION_MS = 1_300L
private const val TENSION_3X_MS = 2_600L

/** How long a stopped reel takes to let go of that tension. */
private const val RELEASE_MS = 200L

/** The winner's size when it lands and where that settles, then how much it breathes. */
private const val PUNCH_SCALE = 1.55f
private const val WINNER_SCALE = 1.1f
private const val PUNCH_MS = 380L
private const val BREATH_SCALE = 0.02f
private const val BREATH_PERIOD_MS = 1_800f

/** The starburst behind a landing: how small it starts, how fast it bursts open, and how it pulses. */
private const val BURST_START_SCALE = 0.15f
private const val BURST_OPEN_MS = 650f
private const val BURST_PULSE = 0.05f
private const val BURST_PULSE_PERIOD_MS = 1_400f

/** The screen shake of a landing: its length and how fast it swings. */
private const val SHAKE_MS = 420L
private const val SHAKE_X_SPEED = 0.09f
private const val SHAKE_Y_SPEED = 0.117f

/** The heartbeats before a 3x dye lands, in ms before the stop. */
private val HEARTBEATS_MS = longArrayOf(2_400, 2_200, 1_600, 1_400, 800, 600)

/**
 * What a landing sets off: how far it shakes the screen, in pixels, its [sparks] and how fast they
 * fly, its confetti, and the blows it comes in, in ms after the stop, matching the beats of its sound.
 */
class HitForce(val shakePx: Float, val sparks: Int, val sparkSpeed: Float, val confetti: Int, vararg val blowsMs: Long)

private val NORMAL_FORCE = HitForce(shakePx = 3f, sparks = 36, sparkSpeed = 230f, confetti = 0, 0)
private val WANTED_FORCE = HitForce(shakePx = 6f, sparks = 80, sparkSpeed = 340f, confetti = 0, 0, 400)
private val TOP_FORCE = HitForce(shakePx = 8f, sparks = 90, sparkSpeed = 420f, confetti = 90, 0)
private val JACKPOT_FORCE =
    HitForce(shakePx = 12f, sparks = 130, sparkSpeed = 520f, confetti = 260, 0, 1_200, 2_000, 2_800)

val RevealHit.force: HitForce
    get() = when (this) {
        RevealHit.NORMAL -> NORMAL_FORCE
        RevealHit.WANTED -> WANTED_FORCE
        RevealHit.TOP -> TOP_FORCE
        RevealHit.JACKPOT -> JACKPOT_FORCE
    }

/** How long ago the latest blow of a landing [sinceMs] ago was. */
fun RevealHit.sinceBlow(sinceMs: Long): Long = sinceMs - (force.blowsMs.lastOrNull { it <= sinceMs } ?: 0L)

private const val SPARK_MIN_SPEED = 0.25f
private const val SPARK_DRAG = 2.6f
private const val SPARK_LIFT = 70f
private const val GRAVITY = 230f
private val SPARK_LIFE_MS = 700..1_500
private val SPARK_SIZES = 2..4

private const val CONFETTI_SPREAD_MS = 4_500
private val CONFETTI_SPEEDS = 70..150
private const val CONFETTI_SWAY_PX = 10f
private const val CONFETTI_SWAY_SPEED = 3f

/** `1` when something happened [sinceMs] ago = 0, falling to `0` over [durationMs]; `0` before it. */
fun impact(sinceMs: Long, durationMs: Long): Float =
    if (sinceMs < 0) 0f else (1f - sinceMs.toFloat() / durationMs).coerceAtLeast(0f)

/** How far off its place strip [index] still is, from `1` to `0`, a little below it as it overshoots. */
fun introOffset(index: Int, elapsedMs: Long): Float {
    return easeWithOvershoot((elapsedMs - index * INTRO_STAGGER_MS) / INTRO_MS)
}

/** What is left of a movement at [progress]: from `1` to `0`, a little below it on the way. */
private fun easeWithOvershoot(progress: Float): Float {
    val left = 1f - progress.coerceIn(0f, 1f)
    return left * left * ((OVERSHOOT + 1) * left - OVERSHOOT)
}

/** The size of the starburst [sinceMs] after a landing: it bursts open past its full size, then pulses around it. */
fun burstScale(sinceMs: Long): Float {
    val opened = 1f - (1f - BURST_START_SCALE) * easeWithOvershoot(sinceMs / BURST_OPEN_MS)
    return opened + BURST_PULSE * sin(sinceMs / BURST_PULSE_PERIOD_MS * 2 * PI.toFloat())
}

/** How tense [reel] is: `0` while it spins freely, `1` as it stops, and quickly back. */
fun tension(reel: RevealReel, elapsedMs: Long): Float {
    if (reel.stopped(elapsedMs)) return impact(elapsedMs - reel.stopMs, RELEASE_MS)
    val length = if (reel.is3x) TENSION_3X_MS else TENSION_MS
    return (1f - (reel.stopMs - elapsedMs).toFloat() / length).coerceAtLeast(0f).pow(2)
}

/** The size of a winner whose last blow was [sinceMs] ago, against a normal tile. */
fun winnerScale(sinceMs: Long): Float {
    val breath = if (sinceMs < PUNCH_MS) 0f else sin((sinceMs - PUNCH_MS) / BREATH_PERIOD_MS * 2 * PI.toFloat())
    return WINNER_SCALE + (PUNCH_SCALE - WINNER_SCALE) * impact(sinceMs, PUNCH_MS).pow(2) + BREATH_SCALE * breath
}

/** Where the landings shake the screen to, in pixels. */
fun shake(reels: List<RevealReel>, elapsedMs: Long): Pair<Float, Float> {
    var x = 0f
    var y = 0f
    for (reel in reels) {
        val since = reel.prize.hit.sinceBlow(elapsedMs - reel.stopMs)
        val reach = reel.prize.hit.force.shakePx * impact(since, SHAKE_MS).pow(2)
        x += reach * cos(since * SHAKE_X_SPEED)
        y += reach * sin(since * SHAKE_Y_SPEED)
    }
    return x to y
}

/** Whether a heartbeat before a 3x dye falls between two frames. */
fun heartbeatBetween(reels: List<RevealReel>, fromMs: Long, toMs: Long): Boolean = reels.any { reel ->
    reel.is3x && HEARTBEATS_MS.any { reel.stopMs - it in fromMs + 1..toMs }
}

/** A square thrown from a landing dye; [tint] is how far its color goes toward white. */
class Spark(
    private val speedX: Float, private val speedY: Float, private val lifeMs: Int, val size: Int, val tint: Float,
) {
    /** How much of it is left [sinceMs] after the landing, `0` when it is gone. */
    fun alpha(sinceMs: Long): Float = impact(sinceMs, lifeMs.toLong())

    fun x(sinceMs: Long): Float = speedX * travelled(sinceMs)

    fun y(sinceMs: Long): Float {
        val seconds = sinceMs / MS_PER_SECOND
        return speedY * travelled(sinceMs) + GRAVITY * seconds * seconds / 2
    }

    private fun travelled(sinceMs: Long): Float = (1 - exp(-SPARK_DRAG * sinceMs / MS_PER_SECOND)) / SPARK_DRAG
}

/** The sparks of one blow of [force], thrown all around and a little up. */
fun sparks(force: HitForce, random: Random): List<Spark> {
    return List(force.sparks) {
        val angle = random.nextFloat() * 2 * PI.toFloat()
        val pace = force.sparkSpeed * max(SPARK_MIN_SPEED, random.nextFloat())
        Spark(
            speedX = cos(angle) * pace,
            speedY = sin(angle) * pace - SPARK_LIFT,
            lifeMs = SPARK_LIFE_MS.random(random),
            size = SPARK_SIZES.random(random),
            tint = random.nextFloat(),
        )
    }
}

/** A piece of the confetti a 3x dye brings; [color] picks one of its colors. */
class Confetti(
    private val across: Float, private val delayMs: Int, private val speed: Int, private val phase: Float, val color: Int,
) {
    fun x(sinceMs: Long, width: Int): Float =
        across * width + CONFETTI_SWAY_PX * sin(phase + sinceMs / MS_PER_SECOND * CONFETTI_SWAY_SPEED)

    /** Its height on the screen; above it, so below zero, until its turn comes. */
    fun y(sinceMs: Long): Float = (sinceMs - delayMs) / MS_PER_SECOND * speed

    /** How it has turned, in radians. */
    fun angle(sinceMs: Long): Float = phase + sinceMs / MS_PER_SECOND * CONFETTI_SWAY_SPEED
}

/** [count] pieces of confetti in [colors] colors. */
fun confetti(count: Int, colors: Int, random: Random): List<Confetti> = List(count) {
    Confetti(
        across = random.nextFloat(),
        delayMs = random.nextInt(CONFETTI_SPREAD_MS),
        speed = CONFETTI_SPEEDS.random(random),
        phase = random.nextFloat() * 2 * PI.toFloat(),
        color = random.nextInt(colors),
    )
}
