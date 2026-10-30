package com.dyetracker.youtube

import com.dyetracker.commands.DyeTrackerCommands
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The `/dyetracker youtube` subcommand list and its usage line (task 83-2). */
class YoutubeCommandsTest {

    @Test
    fun `the subcommands are on, off and play`() {
        assertEquals(listOf("on", "off", "play"), DyeTrackerCommands.YOUTUBE_SUBCOMMANDS)
    }

    @Test
    fun `every subcommand appears in the usage line`() {
        for (subcommand in DyeTrackerCommands.YOUTUBE_SUBCOMMANDS) {
            assertTrue(subcommand in DyeTrackerCommands.YOUTUBE_USAGE, subcommand)
        }
    }

    @Test
    fun `the usage line reads as specified`() {
        assertEquals("/dyetracker youtube [on|off|play <id>]", DyeTrackerCommands.YOUTUBE_USAGE)
    }
}
