package com.dyetracker.youtube

import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.core.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The HUD panel's video size and its floor at YouTube's smallest player (task 83-4), and the edit
 * mode grab bar and mouse mapping (task 83-10).
 */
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

    @Test
    fun `the video's top-left is browser pixel 0, 0`() {
        assertEquals(0 to 0, YoutubePanelSize.localToBrowserPx(0.0, 0.0, 1f, 2))
    }

    @Test
    fun `a video-local point is scaled by placement scale and GUI scale`() {
        assertEquals(480 to 270, YoutubePanelSize.localToBrowserPx(240.0, 135.0, 1f, 2))
        assertEquals(30 to 15, YoutubePanelSize.localToBrowserPx(5.0, 2.5, 2f, 3))
    }

    @Test
    fun `a video-local point is rounded to the nearest browser pixel`() {
        assertEquals(2 to 1, YoutubePanelSize.localToBrowserPx(0.75, 0.25, 1f, 2))
    }

    @Test
    fun `at the floor scale and GUI 3 the video's far corner is the browser's size`() {
        val video = YoutubePanelSize.videoGuiSize(GUI_SCALE_3)
        val far = YoutubePanelSize.localToBrowserPx(
            video.width.toDouble(),
            video.height.toDouble(),
            YoutubePanelSize.MIN_SCALE,
            GUI_SCALE_3,
        )
        val pixels = YoutubePanelSize.browserPixels(video, YoutubePanelSize.MIN_SCALE, GUI_SCALE_3)
        assertEquals(pixels.width to pixels.height, far)
    }

    @Test
    fun `a scale under the floor maps like the floor`() {
        assertEquals(
            YoutubePanelSize.localToBrowserPx(100.0, 50.0, YoutubePanelSize.MIN_SCALE, 2),
            YoutubePanelSize.localToBrowserPx(100.0, 50.0, 0.1f, 2),
        )
    }

    @Test
    fun `the grab bar is 10 GUI pixels`() {
        assertEquals(10, YoutubePanelSize.GRAB_BAR_GUI_PX)
    }

    @Test
    fun `the panel is the video plus its frame without the bar, at any scale`() {
        assertEquals(Size(242, 137), YoutubePanelSize.panelGuiSize(2, 1f, grabBar = false))
        assertEquals(Size(162, 92), YoutubePanelSize.panelGuiSize(3, 1f, grabBar = false))
        assertEquals(Size(242, 137), YoutubePanelSize.panelGuiSize(2, YoutubePanelSize.MIN_SCALE, grabBar = false))
    }

    @Test
    fun `at scale 1 and over the grab bar adds its 10 pixels on top and nothing to the width`() {
        for (scale in listOf(1f, 1.5f, 5f)) {
            for (guiScale in 1..MAX_GUI_SCALE) {
                val plain = YoutubePanelSize.panelGuiSize(guiScale, scale, grabBar = false)
                val withBar = YoutubePanelSize.panelGuiSize(guiScale, scale, grabBar = true)
                assertEquals(
                    Size(plain.width, plain.height + YoutubePanelSize.GRAB_BAR_GUI_PX),
                    withBar,
                    "scale $scale, GUI scale $guiScale",
                )
            }
        }
    }

    @Test
    fun `under scale 1 the grab bar is still at least 10 pixels on screen, for the unscaled label`() {
        for (scale in listOf(YoutubePanelSize.MIN_SCALE, 0.8f, 0.99f, 0.1f)) {
            val bar = YoutubePanelSize.grabBarHeight(scale)
            val onScreen = bar * YoutubePanelSize.effectiveScale(scale)
            assertTrue(onScreen >= YoutubePanelSize.GRAB_BAR_GUI_PX, "scale $scale: $bar local px, $onScreen on screen")
        }
    }

    @Test
    fun `the grab bar is 10 local pixels at scale 1 and over`() {
        assertEquals(10, YoutubePanelSize.grabBarHeight(1f))
        assertEquals(10, YoutubePanelSize.grabBarHeight(2.5f))
    }

    @Test
    fun `under scale 1 the grab bar is 10 screen pixels over the scale, rounded up`() {
        assertEquals(14, YoutubePanelSize.grabBarHeight(YoutubePanelSize.MIN_SCALE))
        assertEquals(14, YoutubePanelSize.grabBarHeight(0.1f))
    }

    @Test
    fun `the video sits inside the frame, below the bar when there is one`() {
        assertEquals(Rect(1, 1, 240, 135), YoutubePanelSize.videoArea(2, 1f, grabBar = false))
        assertEquals(Rect(1, 11, 240, 135), YoutubePanelSize.videoArea(2, 1f, grabBar = true))
        assertEquals(Rect(1, 15, 240, 135), YoutubePanelSize.videoArea(2, YoutubePanelSize.MIN_SCALE, grabBar = true))
    }

    @Test
    fun `the video is never under the grab bar`() {
        for (scale in listOf(YoutubePanelSize.MIN_SCALE, 1f, 2f)) {
            for (guiScale in 1..MAX_GUI_SCALE) {
                val video = YoutubePanelSize.videoArea(guiScale, scale, grabBar = true)
                val panel = YoutubePanelSize.panelGuiSize(guiScale, scale, grabBar = true)
                assertTrue(video.y > YoutubePanelSize.grabBarHeight(scale), "scale $scale, GUI scale $guiScale: $video")
                assertTrue(video.bottom < panel.height, "scale $scale, GUI scale $guiScale: $video in $panel")
            }
        }
    }

    private companion object {
        const val GUI_SCALE_3 = 3
        const val MAX_GUI_SCALE = 8
    }
}
