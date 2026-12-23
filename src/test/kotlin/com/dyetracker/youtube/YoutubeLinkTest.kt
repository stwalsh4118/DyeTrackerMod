package com.dyetracker.youtube

import com.dyetracker.youtube.YoutubeLink.Playlist
import com.dyetracker.youtube.YoutubeLink.Video
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Turning a pasted YouTube link into a video or playlist, and the relay page URL for it (task 83-3). */
class YoutubeLinkTest {

    @Test
    fun `a bare video ID is a video`() {
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse(VIDEO_ID))
        assertEquals(Video("a-b_c-d_e-f"), YoutubeLink.parse("a-b_c-d_e-f"))
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("  $VIDEO_ID  "), "trimmed")
    }

    @Test
    fun `watch links on every YouTube host are videos`() {
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://www.youtube.com/watch?v=$VIDEO_ID"))
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://m.youtube.com/watch?v=$VIDEO_ID"))
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://music.youtube.com/watch?v=$VIDEO_ID"))
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("http://WWW.YouTube.com/watch?v=$VIDEO_ID"), "http, any case host")
    }

    @Test
    fun `a link without a scheme gets https`() {
        assertEquals(Video(VIDEO_ID, 90), YoutubeLink.parse("youtube.com/watch?v=$VIDEO_ID&t=90"))
    }

    @Test
    fun `short links are videos`() {
        assertEquals(Video(VIDEO_ID, 90), YoutubeLink.parse("https://youtu.be/$VIDEO_ID?t=1m30s"))
    }

    @Test
    fun `shorts, live, embed and v paths are videos`() {
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://www.youtube.com/shorts/$VIDEO_ID"))
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://www.youtube.com/live/$VIDEO_ID?si=abc"))
        assertEquals(Video(VIDEO_ID, 30), YoutubeLink.parse("https://www.youtube-nocookie.com/embed/$VIDEO_ID?start=30"))
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://youtube-nocookie.com/v/$VIDEO_ID/extra"))
    }

    @Test
    fun `a playlist link is a playlist`() {
        assertEquals(Playlist(LIST_ID), YoutubeLink.parse("https://www.youtube.com/playlist?list=$LIST_ID"))
    }

    @Test
    fun `a watch link with a list is a playlist starting at the video`() {
        assertEquals(
            Playlist(LIST_ID, VIDEO_ID, 3723),
            YoutubeLink.parse("https://www.youtube.com/watch?v=$VIDEO_ID&list=$LIST_ID&t=1h2m3s"),
        )
    }

    @Test
    fun `an invalid list falls back to the video`() {
        assertEquals(Video(VIDEO_ID), YoutubeLink.parse("https://www.youtube.com/watch?v=$VIDEO_ID&list=bad"))
    }

    @Test
    fun `a playlist path without a valid list is not a link`() {
        assertNull(YoutubeLink.parse("https://www.youtube.com/playlist"))
        assertNull(YoutubeLink.parse("https://www.youtube.com/playlist?list=bad"))
    }

    @Test
    fun `an invalid video ID is not a link`() {
        assertNull(YoutubeLink.parse("https://www.youtube.com/watch?v=short"))
        assertNull(YoutubeLink.parse("https://youtu.be/short"))
        assertNull(YoutubeLink.parse("https://www.youtube.com/shorts/dQw4w9WgXcQQ"))
    }

    @Test
    fun `other sites, search words, empty text and other schemes are not links`() {
        assertNull(YoutubeLink.parse("https://vimeo.com/12345"))
        assertNull(YoutubeLink.parse("lofi hip hop"))
        assertNull(YoutubeLink.parse("lofi"))
        assertNull(YoutubeLink.parse(""))
        assertNull(YoutubeLink.parse("   "))
        assertNull(YoutubeLink.parse("ftp://youtube.com/watch?v=$VIDEO_ID"))
        assertNull(YoutubeLink.parse("https://notyoutube.com/watch?v=$VIDEO_ID"))
        assertNull(YoutubeLink.parse("https://www.youtube.com/"), "no video and no list")
    }

    @Test
    fun `near-IDs that aren't 11 URL-safe characters are not links`() {
        assertNull(YoutubeLink.parse("dQw4w9WgXc"), "10 characters")
        assertNull(YoutubeLink.parse("dQw4w9WgXcQQ"), "12 characters")
        assertNull(YoutubeLink.parse("dQw4w9WgX.Q"), "a dot")
    }

    @Test
    fun `every start time form is read`() {
        assertEquals(90, startOf("90"))
        assertEquals(90, startOf("90s"))
        assertEquals(90, startOf("1m30s"))
        assertEquals(3723, startOf("1h2m3s"))
        assertEquals(120, startOf("2m"))
        assertEquals(3600, startOf("1h"))
    }

    @Test
    fun `a zero or unreadable start time is no start`() {
        assertNull(startOf("0"))
        assertNull(startOf("0s"))
        assertNull(startOf("abc"))
        assertNull(startOf(""))
        assertNull(startOf("30s1m"), "components out of order")
        assertNull(startOf("99999999999"), "too large")
    }

    @Test
    fun `the relay URL for a video`() {
        assertEquals("B?v=$VIDEO_ID&t=90&autoplay=1", YoutubeLink.relayUrl("B", Video(VIDEO_ID, 90), true))
        assertEquals("B?v=$VIDEO_ID&autoplay=0", YoutubeLink.relayUrl("B", Video(VIDEO_ID), false))
    }

    @Test
    fun `the relay URL for a playlist`() {
        assertEquals(
            "B?list=$LIST_ID&v=$VIDEO_ID&autoplay=0",
            YoutubeLink.relayUrl("B", Playlist(LIST_ID, VIDEO_ID, null), false),
        )
        assertEquals(
            "B?list=$LIST_ID&v=$VIDEO_ID&t=3723&autoplay=1&vol=40",
            YoutubeLink.relayUrl("B", Playlist(LIST_ID, VIDEO_ID, 3723), true, 40),
        )
        assertEquals("B?list=$LIST_ID&autoplay=1", YoutubeLink.relayUrl("B", Playlist(LIST_ID), true))
    }

    @Test
    fun `without its start a link keeps everything else`() {
        assertEquals(Video(VIDEO_ID), Video(VIDEO_ID, 120).withoutStart())
        assertEquals(Video(VIDEO_ID), Video(VIDEO_ID).withoutStart())
        assertEquals(Playlist(LIST_ID, VIDEO_ID), Playlist(LIST_ID, VIDEO_ID, 3723).withoutStart())
        assertEquals(Playlist(LIST_ID), Playlist(LIST_ID, null, 60).withoutStart())
    }

    @Test
    fun `the relay volume is clamped to 0 to 100`() {
        assertEquals("B?v=$VIDEO_ID&autoplay=0&vol=100", YoutubeLink.relayUrl("B", Video(VIDEO_ID), false, 150))
        assertEquals("B?v=$VIDEO_ID&autoplay=0&vol=0", YoutubeLink.relayUrl("B", Video(VIDEO_ID), false, -5))
    }

    @Test
    fun `the invalid link message reads as specified`() {
        assertEquals(
            "Not a YouTube link. Paste a video, playlist or live link, or an 11-character video ID.",
            YoutubeConstants.INVALID_LINK_MESSAGE,
        )
    }

    /** The start time [t] gives a watch link, or null when it gives none. */
    private fun startOf(t: String): Int? {
        val link = YoutubeLink.parse("https://www.youtube.com/watch?v=$VIDEO_ID&t=$t")
        return (link as Video).startSeconds
    }

    private companion object {
        const val VIDEO_ID = "dQw4w9WgXcQ"
        const val LIST_ID = "PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"
    }
}
