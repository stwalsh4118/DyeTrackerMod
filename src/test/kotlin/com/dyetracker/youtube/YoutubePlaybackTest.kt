package com.dyetracker.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The pause rules and volume of task 83-5: when the panel counts as shown, the effective volume,
 * the show/hide edge tracker, the link restored on join, and which script `pause` sends; and the
 * relative seek of task 83-9; the volume slider's mapping of task 83-7.
 */
class YoutubePlaybackTest {

    private fun shown(
        enabled: Boolean = true,
        inWorld: Boolean = true,
        hudHidden: Boolean = false,
        widgetVisible: Boolean = true,
        controlScreenOpen: Boolean = false,
        editScreenOpen: Boolean = false,
        menuOpen: Boolean = false,
    ) = YoutubePlayback.panelShown(
        enabled = enabled,
        inWorld = inWorld,
        hudHidden = hudHidden,
        widgetVisible = widgetVisible,
        controlScreenOpen = controlScreenOpen,
        editScreenOpen = editScreenOpen,
        menuOpen = menuOpen,
    )

    @Test
    fun `the panel is shown when on, in a world, with the HUD and widget visible`() {
        assertTrue(shown())
    }

    @Test
    fun `F1 hides the panel`() {
        assertFalse(shown(hudHidden = true))
    }

    @Test
    fun `a widget toggled off is not shown`() {
        assertFalse(shown(widgetVisible = false))
    }

    @Test
    fun `out of a world the panel is not shown`() {
        assertFalse(shown(inWorld = false))
    }

    @Test
    fun `with YouTube off the panel is not shown`() {
        assertFalse(shown(enabled = false))
    }

    @Test
    fun `the control screen counts as shown even with the HUD hidden`() {
        assertTrue(shown(hudHidden = true, controlScreenOpen = true))
    }

    @Test
    fun `the control screen counts as shown even with the widget toggled off`() {
        assertTrue(shown(widgetVisible = false, controlScreenOpen = true))
    }

    @Test
    fun `the control screen does not count out of a world or with YouTube off`() {
        assertFalse(shown(inWorld = false, controlScreenOpen = true))
        assertFalse(shown(enabled = false, controlScreenOpen = true))
    }

    @Test
    fun `the HUD edit screen counts as shown with F1 on, as it draws the live video`() {
        assertTrue(shown(hudHidden = true, editScreenOpen = true))
    }

    @Test
    fun `F1 on with no screen open is not shown`() {
        assertFalse(shown(hudHidden = true, editScreenOpen = false))
    }

    @Test
    fun `the HUD edit screen does not count as shown with the widget toggled off`() {
        assertFalse(shown(widgetVisible = false, editScreenOpen = true))
        assertFalse(shown(widgetVisible = false, hudHidden = true, editScreenOpen = true))
    }

    @Test
    fun `the DyeTracker menu counts as not shown even when everything else shows (Q29)`() {
        assertFalse(shown(menuOpen = true))
        assertFalse(shown(menuOpen = true, editScreenOpen = true))
        assertFalse(shown(menuOpen = true, controlScreenOpen = true))
    }

    @Test
    fun `the control screen with no menu open counts as shown`() {
        assertTrue(shown(controlScreenOpen = true, menuOpen = false))
    }

    @Test
    fun `the effective volume is the player's volume scaled by the master volume`() {
        assertEquals(50, YoutubePlayback.effectiveVolume(50, 1f))
        assertEquals(25, YoutubePlayback.effectiveVolume(50, 0.5f))
        assertEquals(0, YoutubePlayback.effectiveVolume(100, 0f))
    }

    @Test
    fun `the effective volume clamps the player's volume to 0-100`() {
        assertEquals(100, YoutubePlayback.effectiveVolume(150, 1f))
        assertEquals(0, YoutubePlayback.effectiveVolume(-5, 1f))
    }

    @Test
    fun `the effective volume clamps the master volume to 0-1`() {
        assertEquals(50, YoutubePlayback.effectiveVolume(50, 2f))
        assertEquals(0, YoutubePlayback.effectiveVolume(50, -1f))
    }

    @Test
    fun `the effective volume rounds half up`() {
        assertEquals(17, YoutubePlayback.effectiveVolume(33, 0.5f))
    }

    @Test
    fun `the tracker starts not shown and reports only edges`() {
        val tracker = ShowHideTracker()
        assertNull(tracker.update(false), "a fresh tracker is already not shown")
        assertEquals(ShowEdge.SHOW, tracker.update(true))
        assertNull(tracker.update(true), "no edge while it stays shown")
        assertEquals(ShowEdge.HIDE, tracker.update(false))
        assertNull(tracker.update(false), "no edge while it stays hidden")
    }

    @Test
    fun `a reset tracker is not shown, so the next show is a SHOW edge and no HIDE is sent`() {
        val tracker = ShowHideTracker()
        tracker.update(true)
        tracker.reset()
        assertNull(tracker.update(false), "a reset counts as already hidden")
        assertEquals(ShowEdge.SHOW, tracker.update(true))
    }

    @Test
    fun `the last link is restored when on, nothing was loaded and it parses`() {
        assertEquals(
            YoutubeLink.Video(VIDEO_ID),
            restoreLink(enabled = true, loadIssued = false, lastLink = " $VIDEO_ID "),
        )
    }

    @Test
    fun `a restored link drops its start time so the saved spot wins (Q28)`() {
        val video = restoreLink(enabled = true, loadIssued = false, lastLink = "https://youtu.be/$VIDEO_ID?t=120")
        assertEquals(YoutubeLink.Video(VIDEO_ID), video)
        assertEquals("B?v=$VIDEO_ID&autoplay=0", YoutubeLink.relayUrl("B", video!!, autoplay = false))
        assertEquals(
            YoutubeLink.Playlist(LIST_ID, VIDEO_ID),
            restoreLink(
                enabled = true,
                loadIssued = false,
                lastLink = "https://www.youtube.com/watch?v=$VIDEO_ID&list=$LIST_ID&t=1h2m3s",
            ),
        )
    }

    @Test
    fun `nothing is restored when off, after a load, or with no readable last link`() {
        assertNull(restoreLink(enabled = false, loadIssued = false, lastLink = VIDEO_ID))
        assertNull(restoreLink(enabled = true, loadIssued = true, lastLink = VIDEO_ID))
        assertNull(restoreLink(enabled = true, loadIssued = false, lastLink = ""))
        assertNull(restoreLink(enabled = true, loadIssued = false, lastLink = "not a link"))
    }

    @Test
    fun `pause toggles a shown player and only pauses a hidden one`() {
        assertEquals("window.dyetracker&&window.dyetracker.toggle()", pauseCommandJs(shown = true))
        assertEquals("window.dyetracker&&window.dyetracker.pause()", pauseCommandJs(shown = false))
    }

    @Test
    fun `the load resync window lasts about 5 seconds of ticks`() {
        assertEquals(100, YoutubeConstants.LOAD_RESYNC_TICKS)
    }

    @Test
    fun `inside the load resync window a hidden player is sent hide again`() {
        assertEquals(HIDE_JS, resyncJs(resyncTicksLeft = 1, shown = false, enabled = true))
        assertEquals(
            HIDE_JS,
            resyncJs(resyncTicksLeft = YoutubeConstants.LOAD_RESYNC_TICKS, shown = false, enabled = true),
        )
    }

    @Test
    fun `inside the load resync window a shown player is left alone`() {
        assertNull(resyncJs(resyncTicksLeft = 1, shown = true, enabled = true))
    }

    @Test
    fun `once the load resync window has run out nothing is sent`() {
        assertNull(resyncJs(resyncTicksLeft = 0, shown = false, enabled = true))
        assertNull(resyncJs(resyncTicksLeft = 0, shown = false, enabled = false))
    }

    @Test
    fun `with YouTube off inside the load resync window hide is sent`() {
        assertEquals(HIDE_JS, resyncJs(resyncTicksLeft = 1, shown = false, enabled = false))
        assertEquals(HIDE_JS, resyncJs(resyncTicksLeft = 1, shown = true, enabled = false))
    }

    @Test
    fun `seek steps 10 seconds and is limited to an hour either way`() {
        assertEquals(10, YoutubeConstants.SEEK_STEP_SECONDS)
        assertEquals(3600, YoutubeConstants.SEEK_LIMIT_SECONDS)
    }

    @Test
    fun `seek sends the relative seek call`() {
        assertEquals("window.dyetracker&&window.dyetracker.seek(10)", YoutubePlayback.seekJs(10))
        assertEquals("window.dyetracker&&window.dyetracker.seek(-10)", YoutubePlayback.seekJs(-10))
    }

    @Test
    fun `seek clamps the delta to the seek limit`() {
        assertEquals("window.dyetracker&&window.dyetracker.seek(3600)", YoutubePlayback.seekJs(99999))
        assertEquals("window.dyetracker&&window.dyetracker.seek(-3600)", YoutubePlayback.seekJs(-99999))
        assertEquals("window.dyetracker&&window.dyetracker.seek(3600)", YoutubePlayback.seekJs(3600))
        assertEquals("window.dyetracker&&window.dyetracker.seek(-3600)", YoutubePlayback.seekJs(-3600))
    }

    @Test
    fun `the seek line signs a positive delta`() {
        assertEquals("YouTube: seek +10 s.", seekLine(10))
        assertEquals("YouTube: seek -30 s.", seekLine(-30))
        assertEquals("YouTube: seek 0 s.", seekLine(0))
    }

    @Test
    fun `the volume slider's value maps to a whole percent, clamped to 0-100`() {
        assertEquals(0, YoutubePlayback.percentFromSlider(0.0))
        assertEquals(50, YoutubePlayback.percentFromSlider(0.5))
        assertEquals(56, YoutubePlayback.percentFromSlider(0.555))
        assertEquals(100, YoutubePlayback.percentFromSlider(1.2))
        assertEquals(0, YoutubePlayback.percentFromSlider(-1.0))
    }

    @Test
    fun `a volume percent maps to the slider's value, clamped to 0-1`() {
        assertEquals(0.5, YoutubePlayback.sliderFromPercent(50))
        assertEquals(1.0, YoutubePlayback.sliderFromPercent(150))
        assertEquals(0.0, YoutubePlayback.sliderFromPercent(-3))
    }

    private companion object {
        const val VIDEO_ID = "dQw4w9WgXcQ"
        const val LIST_ID = "PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"
        const val HIDE_JS = "window.dyetracker&&window.dyetracker.hide()"
    }
}
