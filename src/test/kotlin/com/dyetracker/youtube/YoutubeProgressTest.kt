package com.dyetracker.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The one start-up chat line left (tasks 83-2 and 83-6): start-up stages show in the HUD panel, so
 * chat only gets "ready" (and [YoutubeConstants.FAILED_MESSAGE] on failure).
 */
class YoutubeProgressTest {

    @Test
    fun `the ready line reads as specified`() {
        assertEquals("YouTube: ready.", YOUTUBE_READY_LINE)
    }

    @Test
    fun `declining the download keeps YouTube off`() {
        assertEquals("YouTube: stays off.", YOUTUBE_STAYS_OFF_LINE)
    }
}
