package com.dyetracker.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

/** The relay URL choice (task 83-2). */
class YoutubeConstantsTest {

    @Test
    fun `a blank override uses the production relay`() {
        assertEquals("https://dyetracker.xyz/embed/youtube.html", YoutubeConstants.RELAY_URL)
        assertEquals(YoutubeConstants.RELAY_URL, relayBase(""))
        assertEquals(YoutubeConstants.RELAY_URL, relayBase("   "))
    }

    @Test
    fun `a set override replaces the production relay`() {
        assertEquals(LOCAL_RELAY, relayBase(LOCAL_RELAY))
    }

    private companion object {
        const val LOCAL_RELAY = "http://localhost:8788/embed/youtube.html"
    }
}
