package com.dyetracker.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the panel and Settings show for Chromium's setup, and when removal can happen now (task 83-6). */
class YoutubeSetupStateTest {

    @Test
    fun `not started this session is installed or not installed`() {
        assertEquals(SetupView.NotInstalled, YoutubeSetupState.view(false, null, UNKNOWN, false))
        assertEquals(SetupView.Installed, YoutubeSetupState.view(true, null, UNKNOWN, false))
    }

    @Test
    fun `downloading carries the rounded percent, or null when unknown`() {
        assertEquals(SetupView.Downloading(42), YoutubeSetupState.view(false, SetupStage.DOWNLOADING, 42.4f, false))
        assertEquals(SetupView.Downloading(43), YoutubeSetupState.view(false, SetupStage.DOWNLOADING, 42.6f, false))
        assertEquals(SetupView.Downloading(0), YoutubeSetupState.view(false, SetupStage.DOWNLOADING, 0f, false))
        assertEquals(SetupView.Downloading(100), YoutubeSetupState.view(false, SetupStage.DOWNLOADING, 100f, false))
        assertEquals(SetupView.Downloading(null), YoutubeSetupState.view(false, SetupStage.DOWNLOADING, UNKNOWN, false))
    }

    @Test
    fun `each later stage maps to its view`() {
        assertEquals(SetupView.Extracting, YoutubeSetupState.view(false, SetupStage.EXTRACTING, UNKNOWN, false))
        assertEquals(SetupView.Starting, YoutubeSetupState.view(true, SetupStage.INSTALL, UNKNOWN, false))
        assertEquals(SetupView.Starting, YoutubeSetupState.view(true, SetupStage.INITIALIZING, UNKNOWN, false))
        assertEquals(SetupView.Starting, YoutubeSetupState.view(false, SetupStage.NOT_STARTED, UNKNOWN, false))
        assertEquals(SetupView.Ready, YoutubeSetupState.view(true, SetupStage.DONE, UNKNOWN, false))
    }

    @Test
    fun `failed wins over every stage`() {
        val stages = listOf<SetupStage?>(null) + SetupStage.entries
        for (installed in listOf(false, true)) {
            for (stage in stages) {
                assertEquals(SetupView.Failed, YoutubeSetupState.view(installed, stage, HALF, true), "$installed $stage")
            }
        }
    }

    @Test
    fun `each label reads as specified`() {
        assertEquals("Not installed", YoutubeSetupState.label(SetupView.NotInstalled))
        assertEquals("Installed", YoutubeSetupState.label(SetupView.Installed))
        assertEquals("Downloading Chromium 42%", YoutubeSetupState.label(SetupView.Downloading(42)))
        assertEquals("Downloading Chromium…", YoutubeSetupState.label(SetupView.Downloading(null)))
        assertEquals("Extracting Chromium…", YoutubeSetupState.label(SetupView.Extracting))
        assertEquals("Starting Chromium…", YoutubeSetupState.label(SetupView.Starting))
        assertEquals("Ready", YoutubeSetupState.label(SetupView.Ready))
        assertEquals(YoutubeConstants.FAILED_MESSAGE, YoutubeSetupState.label(SetupView.Failed))
    }

    @Test
    fun `removal happens now only when Chromium hasn't started this session`() {
        assertTrue(YoutubeSetupState.removeNow(false))
        assertFalse(YoutubeSetupState.removeNow(true))
    }

    @Test
    fun `Chromium can be used without a download only when installed or already starting`() {
        assertFalse(YoutubeSetupState.chromiumAvailable(installed = false, initializationStarted = false))
        assertTrue(YoutubeSetupState.chromiumAvailable(installed = true, initializationStarted = false))
        assertTrue(YoutubeSetupState.chromiumAvailable(installed = false, initializationStarted = true))
        assertTrue(YoutubeSetupState.chromiumAvailable(installed = true, initializationStarted = true))
    }

    @Test
    fun `the opt-in strings read as specified`() {
        assertEquals("~160 MB", YoutubeConstants.DOWNLOAD_SIZE_LABEL)
        assertEquals("mcef-modern", YoutubeConstants.MCEF_DIR_NAME)
        assertEquals("jcef/install.lock", YoutubeConstants.INSTALL_MARKER)
        assertEquals("Download Chromium?", YoutubeConstants.CONFIRM_TITLE)
        assertEquals(
            "The YouTube player needs Chromium (~160 MB, one time). Download it now?",
            YoutubeConstants.CONFIRM_MESSAGE,
        )
        assertEquals(
            "YouTube couldn't start Chromium. It may not be supported in this launcher.",
            YoutubeConstants.FAILED_MESSAGE,
        )
        assertEquals("Chromium removed.", YoutubeConstants.REMOVED_NOW)
        assertEquals("Chromium will be removed the next time Minecraft starts.", YoutubeConstants.REMOVED_ON_RESTART)
        assertEquals("Chromium isn't installed.", YoutubeConstants.NOT_INSTALLED_MESSAGE)
    }

    private companion object {
        /** MCEF's percentage when it isn't known. */
        const val UNKNOWN = -1f

        const val HALF = 50f
    }
}
