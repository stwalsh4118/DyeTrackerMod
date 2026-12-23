package com.dyetracker.rotation

import com.dyetracker.data.DyeRotation

/** How many ticks in a row Vincent's menu has to show the same dyes before they count as all of them. */
private const val SETTLE_TICKS = 5

/** When to stop waiting for them; a little under the reveal's cover timeout, so late dyes stay covered. */
private const val MAX_READ_TICKS = 35

/**
 * Reads Vincent's "Dyes" menu once it has filled. Its items can arrive late or a few at a time, and
 * a read of half of them would save, and reveal, the wrong rotation. One per opened menu; pure.
 */
class RotationMenuRead {

    private var last = DyeRotation()
    private var sameTicks = 0
    private var ticks = 0

    /** Whether [observe] has returned the menu's rotation; it isn't called again after that. */
    var done = false
        private set

    /** Takes what the menu shows this tick; returns it once settled, `null` to keep waiting. Empty when it never did. */
    fun observe(rotation: DyeRotation): DyeRotation? {
        ticks++
        val same = rotation.dyeIds == last.dyeIds && rotation.boosts == last.boosts
        sameTicks = if (same) sameTicks + 1 else 1
        last = rotation
        val settled = !rotation.isEmpty() && sameTicks >= SETTLE_TICKS
        done = settled || ticks >= MAX_READ_TICKS
        return if (settled) rotation else DyeRotation().takeIf { done }
    }
}
