package com.dyetracker.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The relay URL choice, the play URL and the bare video ID check (task 83-2). */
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

    @Test
    fun `the play URL carries the video ID and autoplay`() {
        assertEquals("$LOCAL_RELAY?v=dQw4w9WgXcQ&autoplay=1", playUrl(LOCAL_RELAY, "dQw4w9WgXcQ"))
    }

    @Test
    fun `an 11 character ID of letters, digits, dash and underscore is a video ID`() {
        assertTrue(isVideoId("dQw4w9WgXcQ"))
        assertTrue(isVideoId("a-b_c-d_e-f"))
    }

    @Test
    fun `anything else is not a video ID`() {
        assertFalse(isVideoId(""), "empty")
        assertFalse(isVideoId("dQw4w9WgXc"), "10 characters")
        assertFalse(isVideoId("dQw4w9WgXcQQ"), "12 characters")
        assertFalse(isVideoId("dQw4w9WgX.Q"), "a dot")
        assertFalse(isVideoId("https://youtu.be/dQw4w9WgXcQ"), "a link")
    }

    private companion object {
        const val LOCAL_RELAY = "http://localhost:8788/embed/youtube.html"
    }
}
