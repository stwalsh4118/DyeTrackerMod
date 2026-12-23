package com.dyetracker.session

import com.dyetracker.api.ApiClient.ApiResult
import com.dyetracker.api.SessionDetail
import java.net.HttpURLConnection

/*
 * The session ticker's rules (PBI 89), pure so they are unit-tested without a client: whether a
 * rejoin is inside the disconnect grace, what a tick's result leaves as the current session, and
 * whether a session set outside a start or resume starts the tick loop.
 */

/**
 * Whether a join at [nowMs] is within [SESSION_DISCONNECT_GRACE_MS] of the disconnect at
 * [disconnectAtMs] (inclusive); false when there was no disconnect.
 */
internal fun rejoinWithinGrace(disconnectAtMs: Long?, nowMs: Long): Boolean =
    disconnectAtMs != null && nowMs - disconnectAtMs <= SESSION_DISCONNECT_GRACE_MS

/**
 * The session after a tick: the ticked detail on success, null when the API says it is gone
 * ([sessionGone]), else [current], to try again next interval.
 */
internal fun afterTick(result: ApiResult<SessionDetail>, current: SessionDetail?): SessionDetail? =
    when (result) {
        is ApiResult.Success -> result.data
        is ApiResult.Error -> if (sessionGone(result)) null else current
    }

/** Whether [error] means the session no longer runs: 404 `SESSION_NOT_FOUND` or 409 `SESSION_ENDED`. */
internal fun sessionGone(error: ApiResult.Error): Boolean =
    error.statusCode == HttpURLConnection.HTTP_NOT_FOUND || error.statusCode == HttpURLConnection.HTTP_CONFLICT

/**
 * Whether a session whose `status` is [status] (null for none), set outside a start or resume,
 * starts the tick loop: only when it runs, the player is [connected] and no loop is [loopActive].
 */
internal fun shouldStartTicking(connected: Boolean, loopActive: Boolean, status: String?): Boolean =
    connected && !loopActive && status == SESSION_STATUS_RUNNING
