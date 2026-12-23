package com.dyetracker.menu

import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionListResponse
import com.dyetracker.api.SessionSummary
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.session.SESSION_DELETE_CONFIRM_MS
import com.dyetracker.session.SESSION_STATUS_RUNNING
import com.dyetracker.session.counterGainText
import com.dyetracker.session.counterLabel
import com.dyetracker.session.formatDuration
import com.dyetracker.session.hudGainLine
import com.dyetracker.session.noGainLine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/*
 * The in-game menu's Sessions tab (PBI 89): what it shows, the dye picker's picks and its text,
 * and the past sessions' rows, detail and delete confirm. Pure, so it is unit-tested without a
 * client.
 */

/** What the Sessions tab shows ([sessionsTabState]). */
enum class SessionsTabState {
    /** The link prompt: sessions are for linked players only. */
    UNLINKED,

    /** The running session, with a Stop button. */
    RUNNING,

    /** No session runs: a Start session button. */
    IDLE,

    /** The dye picker a start opens. */
    PICKING,
}

/** The Sessions tab's message for an unlinked player, in the History tab's unlinked style. */
internal const val SESSIONS_NOT_LINKED_TEXT = "Link the mod to use sessions"

/** Between the running header's words and its duration. */
private const val HEADER_SEPARATOR = " · "

private const val RUNNING_HEADER_PREFIX = "Session running"

private const val PICKED_SUFFIX = " picked"

/** A past session's day, e.g. `Oct 26`, in English like the History chart's. */
private val SESSION_DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

/** A past session's start or end time, e.g. `14:05`. */
private val SESSION_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

/** Between the parts of a past session's row. */
private const val ROW_PART_SEPARATOR = "  "

/** Between a row's focus dye names. */
private const val FOCUS_NAME_SEPARATOR = ", "

/** A row's focus for a session without focus dyes. */
private const val ALL_DYES_TEXT = "All dyes"

/** Between a detail header's start and end time. */
private const val TIME_RANGE_SEPARATOR = "–"

private const val ALSO_GAINED_PREFIX = "Also gained ("
private const val ALSO_GAINED_SUFFIX = ")"

/** [picked] with [dyeId] removed when it is picked, else with it added at the end: picks keep their order. */
fun togglePick(picked: List<String>, dyeId: String): List<String> =
    if (dyeId in picked) picked - dyeId else picked + dyeId

/**
 * What the Sessions tab shows: the link prompt for an unlinked player, whatever else holds; else
 * [current] while it runs; else the picker while it is open ([picking]); else the Start button.
 */
fun sessionsTabState(linked: Boolean, current: SessionDetail?, picking: Boolean): SessionsTabState = when {
    !linked -> SessionsTabState.UNLINKED
    current?.status == SESSION_STATUS_RUNNING -> SessionsTabState.RUNNING
    picking -> SessionsTabState.PICKING
    else -> SessionsTabState.IDLE
}

/** The running view's header: `Session running · <duration>` since [detail] started, at [nowMs] on the local clock. */
fun sessionsRunningHeader(detail: SessionDetail, nowMs: Long): String =
    "$RUNNING_HEADER_PREFIX$HEADER_SEPARATOR${formatDuration(nowMs - detail.startedAt)}"

/** The picker's count of picked dyes: `2 picked`. */
fun pickedCountText(count: Int): String = "$count$PICKED_SUFFIX"

/** One dye's line in a past session's detail: its [dyeId] and the session HUD's [text] for it. */
data class DyeLine(val dyeId: String, val text: String)

/** One counter's line in a past session's detail: its API [key] and its [text], `<label> +<gained>`. */
data class CounterLine(val key: String, val text: String)

/**
 * A past session's detail, sorted for the Sessions tab: the [focus] dyes first, then [also] the
 * other dyes and the [counters]. Only a session with focus dyes is [collapsible]: its [also] and
 * [counters] fold under an `Also gained` toggle.
 */
data class DetailSections(
    val focus: List<DyeLine>,
    val also: List<DyeLine>,
    val counters: List<CounterLine>,
    val collapsible: Boolean,
)

/** The past sessions the Sessions tab lists from [sessions]: all but the running one, which shows above them. */
fun listedSessions(sessions: List<SessionSummary>): List<SessionSummary> =
    sessions.filter { it.status != SESSION_STATUS_RUNNING }

/** [page] without the deleted session [id], its other sessions and [SessionListResponse.nextBefore] kept. */
fun withoutSession(page: SessionListResponse, id: Long): SessionListResponse =
    page.copy(sessions = page.sessions.filterNot { it.id == id })

/**
 * A past session's row: `<date> <start time>  <duration>  <profile>  <focus names>` with its start
 * in [zone], e.g. `Oct 26 14:05  1h 5m  Apple  Bone, Fossil`; without a profile name that part is
 * left out, and without focus dyes the names read `All dyes`.
 */
fun sessionRowText(summary: SessionSummary, zone: ZoneId): String {
    val start = Instant.ofEpochMilli(summary.startedAt).atZone(zone)
    val focus = if (summary.focusDyes.isEmpty()) {
        ALL_DYES_TEXT
    } else {
        summary.focusDyes.joinToString(FOCUS_NAME_SEPARATOR) { DyeCatalog.displayNameOr(it) }
    }
    return listOfNotNull(
        "${start.format(SESSION_DAY_FORMAT)} ${start.format(SESSION_TIME_FORMAT)}",
        formatDuration(summary.durationMs),
        summary.profileName,
        focus,
    ).joinToString(ROW_PART_SEPARATOR)
}

/**
 * A past session's detail header: `<date> <start>–<end> · <duration> · <profile>` in [zone], e.g.
 * `Oct 26 14:05–15:10 · 1h 5m · Apple`, without the profile when it has no name. A session without
 * an end yet runs to its start plus its duration.
 */
fun sessionDetailHeader(detail: SessionDetail, zone: ZoneId): String {
    val start = Instant.ofEpochMilli(detail.startedAt).atZone(zone)
    val end = Instant.ofEpochMilli(detail.endedAt ?: (detail.startedAt + detail.durationMs)).atZone(zone)
    val range = "${start.format(SESSION_DAY_FORMAT)} ${start.format(SESSION_TIME_FORMAT)}" +
        "$TIME_RANGE_SEPARATOR${end.format(SESSION_TIME_FORMAT)}"
    return listOfNotNull(range, formatDuration(detail.durationMs), detail.profileName).joinToString(HEADER_SEPARATOR)
}

/**
 * [detail]'s lines, focus first: each focus dye in [SessionDetail.focusDyes] order as the session
 * HUD reads it (`<Name>: no gain yet` without a gain), then every other dye in the API's order, then
 * every counter as `<label> +<gained>` with the HUD's live-counter label. Collapsible with focus
 * dyes only.
 */
fun detailSections(detail: SessionDetail): DetailSections {
    val gains = detail.dyes.associateBy { it.dyeId }
    val focus = detail.focusDyes.map { dyeId -> DyeLine(dyeId, gains[dyeId]?.let(::hudGainLine) ?: noGainLine(dyeId)) }
    val also = detail.dyes
        .filter { it.dyeId !in detail.focusDyes }
        .map { DyeLine(it.dyeId, hudGainLine(it)) }
    val counters = detail.counters.map { CounterLine(it.key, counterGainText(counterLabel(it.key), it.gained.roundToLong())) }
    return DetailSections(focus, also, counters, collapsible = detail.focusDyes.isNotEmpty())
}

/** The detail's toggle over the [hidden] lines it folds: `Also gained (3)`. */
fun alsoGainedText(hidden: Int): String = "$ALSO_GAINED_PREFIX$hidden$ALSO_GAINED_SUFFIX"

/**
 * Whether a Delete armed at [armedAtMs] still waits for its confirming click at [nowMs]: for
 * [SESSION_DELETE_CONFIRM_MS] after the first click, then it resets. Never while disarmed (null).
 */
fun deleteConfirmPending(armedAtMs: Long?, nowMs: Long): Boolean =
    armedAtMs != null && nowMs - armedAtMs in 0 until SESSION_DELETE_CONFIRM_MS
