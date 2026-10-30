package com.dyetracker.youtube

import net.dimaskama.mcef.api.MCEFApi.Initialization.Stage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The chat line for each Chromium start-up stage (task 83-2). */
class YoutubeProgressTest {

    @Test
    fun `each working stage has its line`() {
        assertEquals("YouTube: downloading Chromium…", progressLine(Stage.DOWNLOADING))
        assertEquals("YouTube: extracting Chromium…", progressLine(Stage.EXTRACTING))
        assertEquals("YouTube: starting Chromium…", progressLine(Stage.INSTALL))
        assertEquals("YouTube: starting Chromium…", progressLine(Stage.INITIALIZING))
    }

    @Test
    fun `not started and done have no stage line`() {
        // DONE is reported from the future instead: MCEF also sets DONE when start-up fails.
        assertNull(progressLine(Stage.NOT_STARTED))
        assertNull(progressLine(Stage.DONE))
    }

    @Test
    fun `the final lines read as specified`() {
        assertEquals("YouTube: ready.", YOUTUBE_READY_LINE)
        assertEquals("YouTube: Chromium failed to start. See latest.log.", YOUTUBE_FAILED_LINE)
    }
}
