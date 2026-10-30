package com.dyetracker.youtube

import com.dyetracker.ui.core.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Where the control screen draws the player and the link field below it, and how a mouse position
 * maps to browser pixels (tasks 83-2, 83-3).
 */
class YoutubeScreenLayoutTest {

    @Test
    fun `the player is 80 percent of the width, 16 by 9, centered with the field below`() {
        // 1920x1080 at GUI scale 4: 384x216, then 4 gap + 20 field = 240 tall, centered.
        assertEquals(Rect(48, 15, 384, 216), youtubePlayerRect(480, 270))
    }

    @Test
    fun `a short window shrinks the player so player, gap and field fit 90 percent of the height`() {
        // 800 wide would be 450 tall; 90% of 200 is 180, less 24 for gap + field is 156, so 277x156.
        assertEquals(Rect(361, 10, 277, 156), youtubePlayerRect(1000, 200))
    }

    @Test
    fun `the width is floored`() {
        // 0.8 x 333 = 266.4 -> 266; 266 x 9 / 16 = 149; 149 + 24 = 173 tall, centered in 200.
        assertEquals(Rect(33, 13, 266, 149), youtubePlayerRect(333, 200))
    }

    @Test
    fun `an empty window gives an empty player`() {
        assertEquals(Rect(0, 0, 0, 0), youtubePlayerRect(0, 0))
    }

    @Test
    fun `player, gap and field never exceed 90 percent of the height`() {
        for (height in listOf(30, 100, 200, 270, 541)) {
            val player = youtubePlayerRect(10_000, height)
            val field = youtubeLinkFieldRect(player)
            val maxHeight = (height * YoutubeConstants.SCREEN_HEIGHT_FRACTION).toInt()
            assertTrue(field.bottom - player.y <= maxHeight, "height $height: ${field.bottom - player.y} > $maxHeight")
        }
    }

    @Test
    fun `the link field sits 4 below the player, as wide, 20 tall`() {
        assertEquals(Rect(48, 235, 384, 20), youtubeLinkFieldRect(Rect(48, 15, 384, 216)))
    }

    @Test
    fun `mouse positions map to browser pixels from the player's corner`() {
        assertEquals(0, toBrowserPx(48.0, 48, 4))
        assertEquals(40, toBrowserPx(58.0, 48, 4))
        assertEquals(42, toBrowserPx(58.5, 48, 4))
        assertEquals(-8, toBrowserPx(46.0, 48, 4))
    }
}
