package com.dyetracker.youtube

/** Fixed values of the in-game YouTube player (PBI 83). */
object YoutubeConstants {
    /** The production relay page that hosts the YouTube embed. */
    const val RELAY_URL = "https://dyetracker.xyz/embed/youtube.html"

    /** The id of the single YouTube HUD panel's placement. */
    const val WIDGET_ID = "youtube"

    /** The control screen's player is this fraction of the screen width. */
    const val SCREEN_WIDTH_FRACTION = 0.8f

    /** The control screen's player, gap and link field are at most this fraction of the screen height. */
    const val SCREEN_HEIGHT_FRACTION = 0.9f

    /** The gap between the control screen's player and its link field, in GUI pixels. */
    const val LINK_FIELD_GAP = 4

    /** The control screen's link field height, in GUI pixels. */
    const val LINK_FIELD_HEIGHT = 20

    /** The most characters a YouTube link field (control screen or Settings) takes. */
    const val LINK_FIELD_MAX_LENGTH = 512

    /** The player's aspect ratio, width part. */
    const val ASPECT_W = 16

    /** The player's aspect ratio, height part. */
    const val ASPECT_H = 9

    /** The lowest player volume, in percent. */
    const val VOLUME_MIN = 0

    /** The highest player volume, in percent. */
    const val VOLUME_MAX = 100

    /** The player volume before the player sets one, in percent. */
    const val VOLUME_DEFAULT = 50

    /**
     * Client ticks after a page load during which a player that isn't on screen is sent `hide()`
     * again (100 ticks, about 5 seconds). A script run while the new page is still loading is lost,
     * and a new page plays even if the old one was hidden.
     */
    const val LOAD_RESYNC_TICKS = 100

    /** How far the back and forward keys move the video, in seconds. */
    const val SEEK_STEP_SECONDS = 10

    /** The furthest one seek moves the video either way, in seconds (an hour). */
    const val SEEK_LIMIT_SECONDS = 3600

    /** A bare YouTube video ID: 11 letters, digits, dashes or underscores. */
    val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    /** The line when pasted text isn't a link [YoutubeLink.parse] can read. */
    const val INVALID_LINK_MESSAGE =
        "Not a YouTube link. Paste a video, playlist or live link, or an 11-character video ID."

    /** The one-time Chromium download's size, as the confirm dialog names it. */
    const val DOWNLOAD_SIZE_LABEL = "~160 MB"

    /** MCEF Modern's folder in the Fabric config folder: Chromium (`jcef/`) and its profile (`cache/`). */
    const val MCEF_DIR_NAME = "mcef-modern"

    /** The file jcefmaven writes, relative to [MCEF_DIR_NAME], once Chromium's install has finished. */
    const val INSTALL_MARKER = "jcef/install.lock"

    /** The title of the dialog that asks before downloading Chromium. */
    const val CONFIRM_TITLE = "Download Chromium?"

    /** The message of the dialog that asks before downloading Chromium. */
    const val CONFIRM_MESSAGE = "The YouTube player needs Chromium ($DOWNLOAD_SIZE_LABEL, one time). Download it now?"

    /** The line when Chromium failed to start, which turns YouTube off for the session. */
    const val FAILED_MESSAGE = "YouTube couldn't start Chromium. It may not be supported in this launcher."

    /** The line when `remove` deleted Chromium. */
    const val REMOVED_NOW = "Chromium removed."

    /** The line when `remove` can't delete Chromium now (it is running, or deleting failed). */
    const val REMOVED_ON_RESTART = "Chromium will be removed the next time Minecraft starts."

    /** The line when `remove` finds nothing to delete. */
    const val NOT_INSTALLED_MESSAGE = "Chromium isn't installed."
}

/** The relay page to load: [override] when it isn't blank, else [YoutubeConstants.RELAY_URL]. */
fun relayBase(override: String): String = override.ifBlank { YoutubeConstants.RELAY_URL }

