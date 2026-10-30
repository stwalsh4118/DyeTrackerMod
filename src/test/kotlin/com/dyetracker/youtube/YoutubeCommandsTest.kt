package com.dyetracker.youtube

import com.dyetracker.commands.DyeTrackerCommands
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The `/dyetracker youtube` subcommand list and its usage line (tasks 83-2, 83-3, 83-4). */
class YoutubeCommandsTest {

    @Test
    fun `the subcommands are on, off, play, toggle and edit`() {
        assertEquals(listOf("on", "off", "play", "toggle", "edit"), DyeTrackerCommands.YOUTUBE_SUBCOMMANDS)
    }

    @Test
    fun `every subcommand appears in the usage line`() {
        for (subcommand in DyeTrackerCommands.YOUTUBE_SUBCOMMANDS) {
            assertTrue(subcommand in DyeTrackerCommands.YOUTUBE_USAGE, subcommand)
        }
    }

    @Test
    fun `the usage line reads as specified`() {
        assertEquals("/dyetracker youtube [on|off|play <link>|toggle|edit]", DyeTrackerCommands.YOUTUBE_USAGE)
    }
}
