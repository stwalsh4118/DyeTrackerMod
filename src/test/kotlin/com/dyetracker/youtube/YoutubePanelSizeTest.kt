package com.dyetracker.youtube

import com.dyetracker.ui.core.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The HUD panel's video size and its floor at YouTube's smallest player (task 83-4). */
class YoutubePanelSizeTest {

    @Test
    fun `a scale under the floor is raised to it`() {
        assertEquals(YoutubePanelSize.MIN_SCALE, YoutubePanelSize.effectiveScale(0.1f))
    }

    @Test
    fun `a scale at or over the floor is kept`() {
        assertEquals(YoutubePanelSize.MIN_SCALE, YoutubePanelSize.effectiveScale(YoutubePanelSize.MIN_SCALE))
        assertEquals(1.0f, YoutubePanelSize.effectiveScale(1.0f))
        assertEquals(2.5f, YoutubePanelSize.effectiveScale(2.5f))
    }

    @Test
    fun `the floor is 356 over 480`() {
        assertEquals(356f / 480f, YoutubePanelSize.MIN_SCALE)
    }

    @Test
    fun `the video is 480 by 270 real pixels in GUI pixels, rounded up`() {
        assertEquals(Size(480, 270), YoutubePanelSize.videoGuiSize(1))
        assertEquals(Size(240, 135), YoutubePanelSize.videoGuiSize(2))
        assertEquals(Size(160, 90), YoutubePanelSize.videoGuiSize(3))
        assertEquals(Size(120, 68), YoutubePanelSize.videoGuiSize(4))
    }

    @Test
    fun `the browser is the video size times scale times GUI scale`() {
        assertEquals(Size(480, 270), YoutubePanelSize.browserPixels(Size(240, 135), 1f, 2))
        assertEquals(Size(960, 540), YoutubePanelSize.browserPixels(Size(160, 90), 2f, 3))
    }

    @Test
    fun `the browser is never under 356 by 200 at a scale under the floor`() {
        val pixels = YoutubePanelSize.browserPixels(Size(240, 135), 0.1f, 2)
        assertTrue(pixels.width >= YoutubePanelSize.MIN_WIDTH_PX, "width $pixels")
        assertTrue(pixels.height >= YoutubePanelSize.MIN_HEIGHT_PX, "height $pixels")
    }

    @Test
    fun `the floor holds at every GUI scale`() {
        for (guiScale in 1..MAX_GUI_SCALE) {
            val pixels = YoutubePanelSize.browserPixels(YoutubePanelSize.videoGuiSize(guiScale), 0.1f, guiScale)
            assertTrue(pixels.width >= YoutubePanelSize.MIN_WIDTH_PX, "GUI scale $guiScale: $pixels")
            assertTrue(pixels.height >= YoutubePanelSize.MIN_HEIGHT_PX, "GUI scale $guiScale: $pixels")
        }
    }

    private companion object {
        const val MAX_GUI_SCALE = 8
    }
}
