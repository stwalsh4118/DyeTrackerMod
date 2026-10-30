package com.dyetracker.menu

import com.dyetracker.api.SessionDetail
import com.dyetracker.session.SESSION_STATUS_RUNNING
import com.dyetracker.session.formatDuration

/*
 * The in-game menu's Sessions tab (PBI 89): what it shows, the dye picker's picks and its text.
 * Pure, so it is unit-tested without a client.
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
