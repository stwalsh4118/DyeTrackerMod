package com.dyetracker.rotation

import com.dyetracker.data.DyeRotation
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * What the rotation reveal (PBI 95) shows and when: one case-opening reel per dye in the rotation.
 * Pure, so it is unit-tested without a client; RotationReveal draws it.
 */

/** When SkyBlock year 1 began and how long a year lasts; mirrors `packages/shared/src/constants/rotation.ts`. */
private const val SKYBLOCK_EPOCH_MS = 1_560_275_700_000L
private const val SKYBLOCK_YEAR_MS = 446_400_000L

/** How long the first reel spins, and how much longer each next one does. The tension track is timed to these, for up to three reels. */
private const val FIRST_SPIN_MS = 4_000L
private const val SPIN_STAGGER_MS = 1_600L

/** How much longer a 3x dye's reel keeps the player waiting. */
private const val EXTRA_3X_MS = 1_600L

/** Tiles the first reel travels, and how many more each next one does. */
private const val FIRST_TRAVEL_TILES = 34
private const val TRAVEL_STAGGER_TILES = 9

/** The tile a reel starts on, leaving tiles to its left, and the tiles to the right of the winner. */
private const val START_TILE = 6
private const val TRAILING_TILES = 6

/** How strongly a reel slows down: the speed falls with this power minus one. */
private const val SLOWDOWN_POWER = 4

/** The furthest from the winner's middle a reel stops, in tiles, before it slides onto it. */
private const val MAX_STOP_OFFSET = 0.38f
private const val SETTLE_MS = 250L

/** How long the finished reveal stays up when the player doesn't click, then goes dark, then fades from the menu. */
private const val RESULT_HOLD_MS = 6_000L
private const val JACKPOT_HOLD_MS = 9_000L
private const val DARKEN_MS = 250L
private const val FADE_MS = 300L

private const val NO_BOOST = 1

/** How big a landing is: a dye the player wants lands bigger than any other 2x one, a 3x bigger still, and a wanted 3x biggest. */
enum class RevealHit { NORMAL, WANTED, TOP, JACKPOT }

/** A dye in the rotation, its [boost], `1` when it has none, and whether the player [wanted] it. */
data class RevealPrize(val dyeId: String, val boost: Int, val wanted: Boolean = false) {
    val hit: RevealHit
        get() = when {
            boost >= BOOST_3X_MULTIPLIER -> if (wanted) RevealHit.JACKPOT else RevealHit.TOP
            else -> if (wanted) RevealHit.WANTED else RevealHit.NORMAL
        }
}

/** One reel: the [tiles] that pass by, the [winner]'s index in them, how far off it stops and when. */
class RevealReel(
    val prize: RevealPrize,
    val tiles: List<String>,
    val winner: Int,
    private val stopOffset: Float,
    val stopMs: Long,
) {
    /** The tile index under the marker at [elapsedMs], fractional between two tiles. */
    fun position(elapsedMs: Long): Float {
        val stop = winner + stopOffset
        if (elapsedMs >= stopMs) {
            val settled = ((elapsedMs - stopMs).toFloat() / SETTLE_MS).coerceAtMost(1f)
            return stop - stopOffset * settled
        }
        val progress = elapsedMs.coerceAtLeast(0L).toFloat() / stopMs
        return START_TILE + (stop - START_TILE) * (1f - (1f - progress).pow(SLOWDOWN_POWER))
    }

    fun stopped(elapsedMs: Long): Boolean = elapsedMs >= stopMs

    val is3x: Boolean get() = prize.boost >= BOOST_3X_MULTIPLIER
}

/** The [reels] of one reveal, in the order they stop, and its timing. */
class RevealTimeline(val reels: List<RevealReel>) {

    private val lastStopMs: Long get() = reels.maxOf { it.stopMs }

    /** When the last reel has stopped and settled. */
    val resultMs: Long = lastStopMs + SETTLE_MS

    /** When the reveal starts to close, by itself. */
    val fadeMs: Long = resultMs + if (reels.any { it.prize.hit == RevealHit.JACKPOT }) JACKPOT_HOLD_MS else RESULT_HOLD_MS

    /** Which strip from the top reel [index] is: the last to stop is in the middle, the others around it. */
    fun row(index: Int): Int {
        val middle = reels.size / 2
        return when {
            index == reels.lastIndex -> middle
            index < middle -> index
            else -> index + 1
        }
    }

    /** When the reveal is gone. */
    val endMs: Long = fadeMs + DARKEN_MS + FADE_MS

    /** How far the reels have gone dark at [elapsedMs], `1` when only the cover is left. */
    fun darkness(elapsedMs: Long): Float = ((elapsedMs - fadeMs).toFloat() / DARKEN_MS).coerceIn(0f, 1f)

    /** How much of the cover is left at [elapsedMs]: `1` until it fades, `0` at [endMs]. */
    fun cover(elapsedMs: Long): Float = ((endMs - elapsedMs).toFloat() / FADE_MS).coerceIn(0f, 1f)

    /** Where a click at [elapsedMs] jumps to: the last landing while reels spin, then the fade. */
    fun skipFrom(elapsedMs: Long): Long = when {
        elapsedMs < lastStopMs -> lastStopMs
        elapsedMs < resultMs -> elapsedMs
        else -> max(elapsedMs, fadeMs)
    }

    /** Whether any reel moved on to another tile between two frames. */
    fun ticked(fromMs: Long, toMs: Long): Boolean = reels.any {
        !it.stopped(fromMs) && it.position(fromMs).roundToInt() != it.position(toMs).roundToInt()
    }

    /** The last reel that stopped between two frames, or `null`. */
    fun stoppedBetween(fromMs: Long, toMs: Long): RevealReel? =
        reels.lastOrNull { !it.stopped(fromMs) && it.stopped(toMs) }

    companion object {
        /**
         * The reveal of [rotation], its highest boost last, or `null` when it has no dyes. The
         * tiles passing by are random dyes from [pool], never the same one twice in a row. The
         * player wants the dyes in [wanted].
         */
        fun of(
            rotation: DyeRotation, pool: List<String>, random: Random = Random.Default, wanted: Set<String> = emptySet(),
        ): RevealTimeline? {
            if (rotation.isEmpty()) return null
            val prizes = rotation.dyeIds
                .map { RevealPrize(it, rotation.boosts?.get(it) ?: NO_BOOST, it in wanted) }
                .sortedBy { it.boost }
            return RevealTimeline(prizes.mapIndexed { index, prize -> reel(index, prize, pool, random) })
        }

        private fun reel(index: Int, prize: RevealPrize, pool: List<String>, random: Random): RevealReel {
            val winner = START_TILE + FIRST_TRAVEL_TILES + index * TRAVEL_STAGGER_TILES
            val tiles = ArrayList<String>(winner + TRAILING_TILES + 1)
            repeat(winner + TRAILING_TILES + 1) { i ->
                // Neither next to itself nor next to the winner, so the winner is never in doubt.
                val beside = setOfNotNull(tiles.lastOrNull(), prize.dyeId.takeIf { i == winner - 1 })
                tiles += if (i == winner) prize.dyeId else pool.filter { it !in beside }.random(random)
            }
            return RevealReel(
                prize = prize,
                tiles = tiles,
                winner = winner,
                stopOffset = (random.nextFloat() * 2 - 1) * MAX_STOP_OFFSET,
                stopMs = FIRST_SPIN_MS + index * SPIN_STAGGER_MS +
                    if (prize.boost >= BOOST_3X_MULTIPLIER) EXTRA_3X_MS else 0L,
            )
        }
    }
}

/** The SkyBlock year at [nowMs]. */
fun skyblockYear(nowMs: Long): Int = ((nowMs - SKYBLOCK_EPOCH_MS) / SKYBLOCK_YEAR_MS).toInt() + 1

/**
 * Whether Vincent's menu will probably show a new rotation at [nowMs], judged before it has loaded:
 * none is [saved] yet, or it is from an earlier SkyBlock year.
 */
fun expectsNewRotation(saved: DyeRotation?, nowMs: Long): Boolean {
    if (saved == null || saved.isEmpty()) return true
    val year = saved.skyblockYear ?: return false
    return year < skyblockYear(nowMs)
}

/** Whether [fresh], just read from Vincent's menu, is another rotation than the one [saved] before it. */
fun isNewRotation(saved: DyeRotation?, fresh: DyeRotation): Boolean {
    if (fresh.isEmpty()) return false
    if (saved == null || saved.isEmpty()) return true
    return if (saved.skyblockYear != null && fresh.skyblockYear != null) {
        saved.skyblockYear != fresh.skyblockYear
    } else {
        saved.dyeIds.toSet() != fresh.dyeIds.toSet()
    }
}
