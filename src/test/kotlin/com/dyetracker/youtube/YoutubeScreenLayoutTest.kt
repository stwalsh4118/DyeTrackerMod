package com.dyetracker.youtube

import com.dyetracker.ui.core.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where the control screen draws the player, and how a mouse position maps to browser pixels (task 83-2). */
class YoutubeScreenLayoutTest {

    @Test
    fun `the player is 80 percent of the width, 16 by 9, centered`() {
        // 1920x1080 at GUI scale 4.
        assertEquals(Rect(48, 27, 384, 216), youtubePlayerRect(480, 270))
    }

    @Test
    fun `a short window shrinks the player to 90 percent of the height`() {
        // 800 wide would be 450 tall; 90% of 200 is 180, so 320x180.
        assertEquals(Rect(340, 10, 320, 180), youtubePlayerRect(1000, 200))
    }

    @Test
    fun `the width is floored`() {
        // 0.8 x 333 = 266.4 -> 266; 266 x 9 / 16 = 149.
        assertEquals(Rect(33, 25, 266, 149), youtubePlayerRect(333, 200))
    }

    @Test
    fun `an empty window gives an empty player`() {
        assertEquals(Rect(0, 0, 0, 0), youtubePlayerRect(0, 0))
    }

    @Test
    fun `mouse positions map to browser pixels from the player's corner`() {
        assertEquals(0, toBrowserPx(48.0, 48, 4))
        assertEquals(40, toBrowserPx(58.0, 48, 4))
        assertEquals(42, toBrowserPx(58.5, 48, 4))
        assertEquals(-8, toBrowserPx(46.0, 48, 4))
    }
}
