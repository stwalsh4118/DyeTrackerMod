package com.dyetracker.youtube

import com.dyetracker.commands.DyeTrackerCommands
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The `/dyetracker youtube` subcommand list and its usage line (tasks 83-2 to 83-6 and 83-9). */
class YoutubeCommandsTest {

    @Test
    fun `the subcommands are on, off, play, pause, stop, volume, toggle, edit, seek and remove`() {
        assertEquals(
            listOf("on", "off", "play", "pause", "stop", "volume", "toggle", "edit", "seek", "remove"),
            DyeTrackerCommands.YOUTUBE_SUBCOMMANDS,
        )
    }

    @Test
    fun `every subcommand appears in the usage line`() {
        for (subcommand in DyeTrackerCommands.YOUTUBE_SUBCOMMANDS) {
            assertTrue(subcommand in DyeTrackerCommands.YOUTUBE_USAGE, subcommand)
        }
    }

    @Test
    fun `the usage line reads as specified`() {
        assertEquals(
            "/dyetracker youtube [on|off|play <link>|pause|stop|volume <0-100>|toggle|edit|seek <±seconds>|remove]",
            DyeTrackerCommands.YOUTUBE_USAGE,
        )
    }
}
