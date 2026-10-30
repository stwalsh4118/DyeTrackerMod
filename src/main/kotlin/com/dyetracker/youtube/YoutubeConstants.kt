package com.dyetracker.youtube

/** Fixed values of the in-game YouTube player (PBI 83). */
object YoutubeConstants {
    /** The production relay page that hosts the YouTube embed. */
    const val RELAY_URL = "https://dyetracker.xyz/embed/youtube.html"

    /** The control screen's player is this fraction of the screen width. */
    const val SCREEN_WIDTH_FRACTION = 0.8f

    /** The control screen's player is at most this fraction of the screen height. */
    const val SCREEN_HEIGHT_FRACTION = 0.9f

    /** The player's aspect ratio, width part. */
    const val ASPECT_W = 16

    /** The player's aspect ratio, height part. */
    const val ASPECT_H = 9

    /** A bare YouTube video ID: 11 letters, digits, dashes or underscores. */
    val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
}

/** The relay page to load: [override] when it isn't blank, else [YoutubeConstants.RELAY_URL]. */
fun relayBase(override: String): String = override.ifBlank { YoutubeConstants.RELAY_URL }

/** The relay page URL that plays [videoId] from [base] at once. */
fun playUrl(base: String, videoId: String): String = "$base?v=$videoId&autoplay=1"

/** True when [text] is a bare YouTube video ID. */
fun isVideoId(text: String): Boolean = YoutubeConstants.VIDEO_ID_REGEX.matches(text)
