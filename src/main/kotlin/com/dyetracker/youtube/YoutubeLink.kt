package com.dyetracker.youtube

import java.net.URI
import java.net.URISyntaxException

/**
 * What a pasted YouTube link plays (PBI 83): one video, or a playlist optionally starting at one of
 * its videos. [parse] reads every common link form and a bare video ID; [relayUrl] builds the relay
 * page URL that plays it.
 */
sealed interface YoutubeLink {

    /**
     * This link with no start time, so the relay page plays from the spot it saved for the video
     * (Q28: a restore after a restart). Everything else is kept.
     */
    fun withoutStart(): YoutubeLink

    /** The video [id], from [startSeconds] when set. */
    data class Video(val id: String, val startSeconds: Int? = null) : YoutubeLink {
        override fun withoutStart(): Video = copy(startSeconds = null)
    }

    /** The playlist [listId], from its video [videoId] and [startSeconds] when set. */
    data class Playlist(val listId: String, val videoId: String? = null, val startSeconds: Int? = null) : YoutubeLink {
        override fun withoutStart(): Playlist = copy(startSeconds = null)
    }

    companion object {
        private const val HTTPS_PREFIX = "https://"
        private const val SHORT_LINK_HOST = "youtu.be"
        private const val WATCH_SEGMENT = "watch"
        private const val PLAYLIST_SEGMENT = "playlist"
        private const val VIDEO_PARAM = "v"
        private const val LIST_PARAM = "list"
        private const val TIME_PARAM = "t"
        private const val START_PARAM = "start"
        private const val AUTOPLAY_PARAM = "autoplay"
        private const val VOLUME_PARAM = "vol"
        private const val VOLUME_MIN = 0
        private const val VOLUME_MAX = 100
        private const val SECONDS_PER_MINUTE = 60L
        private const val SECONDS_PER_HOUR = 3600L

        private val SCHEMES = setOf("http", "https")

        private val HOSTS = setOf(
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "music.youtube.com",
            "youtube-nocookie.com",
            "www.youtube-nocookie.com",
            SHORT_LINK_HOST,
        )

        /** Path segments followed by the video ID: `/shorts/<id>`, `/live/<id>`, `/embed/<id>`, `/v/<id>`. */
        private val ID_PATH_SEGMENTS = setOf("shorts", "live", "embed", "v")

        /** A URI scheme at the start of the text, such as `https://` or `ftp://`. */
        private val SCHEME_REGEX = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

        private val LIST_ID_REGEX = Regex("^[A-Za-z0-9_-]{10,64}$")

        /** A start time in seconds, bare: `90`. */
        private val SECONDS_REGEX = Regex("^\\d+$")

        /** A start time in h/m/s components, in that order, each optional: `1h2m3s`, `2m`, `90s`. */
        private val HMS_REGEX = Regex("^(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?$")

        /**
         * The video or playlist [text] links to, or null when it isn't a YouTube link: a bare
         * 11-character video ID, or an http(s) link on a YouTube host (`https://` is assumed when
         * there is no scheme). A link with both a video and a valid playlist is the playlist,
         * starting at that video.
         */
        fun parse(text: String): YoutubeLink? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            if (YoutubeConstants.VIDEO_ID_REGEX.matches(trimmed)) return Video(trimmed)

            val uri = toUri(trimmed) ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (uri.scheme?.lowercase() !in SCHEMES || host !in HOSTS) return null

            val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
            val query = queryParams(uri.rawQuery)
            val videoId = videoIdCandidate(host, segments, query)
            if (videoId != null && !YoutubeConstants.VIDEO_ID_REGEX.matches(videoId)) return null
            val listId = query[LIST_PARAM]?.takeIf { LIST_ID_REGEX.matches(it) }
            val start = startSeconds(query[TIME_PARAM] ?: query[START_PARAM])

            return when {
                listId != null -> Playlist(listId, videoId, start)
                segments.firstOrNull() == PLAYLIST_SEGMENT -> null
                videoId != null -> Video(videoId, start)
                else -> null
            }
        }

        /**
         * The relay page URL at [base] that plays [link], with `autoplay` from [autoplay] and `vol`
         * only when [volume] is set (clamped to 0–100). IDs are URL-safe already, so nothing is encoded.
         */
        fun relayUrl(base: String, link: YoutubeLink, autoplay: Boolean, volume: Int? = null): String {
            val params = buildList {
                when (link) {
                    is Video -> {
                        add("$VIDEO_PARAM=${link.id}")
                        link.startSeconds?.let { add("$TIME_PARAM=$it") }
                    }
                    is Playlist -> {
                        add("$LIST_PARAM=${link.listId}")
                        link.videoId?.let { add("$VIDEO_PARAM=$it") }
                        link.startSeconds?.let { add("$TIME_PARAM=$it") }
                    }
                }
                add("$AUTOPLAY_PARAM=${if (autoplay) 1 else 0}")
                volume?.let { add("$VOLUME_PARAM=${it.coerceIn(VOLUME_MIN, VOLUME_MAX)}") }
            }
            return "$base?${params.joinToString("&")}"
        }

        /** [text] as a URI, with `https://` put in front when it has no scheme; null when it isn't one. */
        private fun toUri(text: String): URI? {
            val withScheme = if (SCHEME_REGEX.containsMatchIn(text)) text else HTTPS_PREFIX + text
            return try {
                URI(withScheme)
            } catch (_: URISyntaxException) {
                null
            }
        }

        /** The query's parameters by name; the first value wins when a name repeats. */
        private fun queryParams(rawQuery: String?): Map<String, String> {
            if (rawQuery.isNullOrEmpty()) return emptyMap()
            val params = LinkedHashMap<String, String>()
            for (pair in rawQuery.split('&')) {
                val name = pair.substringBefore('=')
                if (pair.contains('=')) params.putIfAbsent(name, pair.substringAfter('='))
            }
            return params
        }

        /**
         * The video ID the link names, not yet checked, or null when it names none. First match wins:
         * `youtu.be/<id>`, `/watch?v=<id>`, then `/shorts|live|embed|v/<id>`.
         */
        private fun videoIdCandidate(host: String, segments: List<String>, query: Map<String, String>): String? {
            val first = segments.firstOrNull() ?: return null
            return when {
                host == SHORT_LINK_HOST -> first
                first == WATCH_SEGMENT -> query[VIDEO_PARAM]
                first in ID_PATH_SEGMENTS -> segments.getOrNull(1)
                else -> null
            }
        }

        /** The start time [value] gives in seconds, or null when it is missing, unreadable, 0 or too large. */
        private fun startSeconds(value: String?): Int? {
            if (value.isNullOrEmpty()) return null
            val seconds = if (SECONDS_REGEX.matches(value)) {
                value.toLongOrNull()
            } else {
                hmsSeconds(value)
            } ?: return null
            return seconds.takeIf { it in 1..Int.MAX_VALUE }?.toInt()
        }

        /**
         * The seconds in an h/m/s start time such as `1h2m3s`, or null when it isn't one or a
         * component is past [Int.MAX_VALUE] (so the sum can't overflow a Long).
         */
        private fun hmsSeconds(value: String): Long? {
            val groups = HMS_REGEX.matchEntire(value)?.groupValues ?: return null
            val (hours, minutes, seconds) = groups.drop(1).map { component ->
                if (component.isEmpty()) 0L else component.toLongOrNull()?.takeIf { it <= Int.MAX_VALUE } ?: return null
            }
            return hours * SECONDS_PER_HOUR + minutes * SECONDS_PER_MINUTE + seconds
        }
    }
}
