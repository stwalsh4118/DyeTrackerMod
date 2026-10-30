package com.dyetracker.session

import com.dyetracker.api.ApiClient.ApiResult
import com.dyetracker.api.SessionDetail
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit coverage for the session ticker's rules (89-8): a rejoin counts as inside the disconnect
 * grace up to exactly 10 minutes, and a tick's result replaces the session on success, drops it
 * on a 404 / 409 and keeps it on any other error (a 500 or a network error).
 */
class SessionTimelineTest {

    private val disconnectAtMs = 1_000_000L
    private val minuteMs = 60_000L

    private val current = SessionDetail(id = 7, status = "running", durationMs = 5 * minuteMs)
    private val ticked = SessionDetail(id = 7, status = "running", durationMs = 10 * minuteMs)

    // --- rejoinWithinGrace ---------------------------------------------------

    @Test
    fun `rejoinWithinGrace is false with no disconnect`() {
        assertFalse(rejoinWithinGrace(null, disconnectAtMs))
    }

    @Test
    fun `rejoinWithinGrace is true 9 minutes after the disconnect`() {
        assertTrue(rejoinWithinGrace(disconnectAtMs, disconnectAtMs + 9 * minuteMs))
    }

    @Test
    fun `rejoinWithinGrace is true exactly 10 minutes after the disconnect`() {
        assertTrue(rejoinWithinGrace(disconnectAtMs, disconnectAtMs + 10 * minuteMs))
    }

    @Test
    fun `rejoinWithinGrace is false 10 minutes 1 second after the disconnect`() {
        assertFalse(rejoinWithinGrace(disconnectAtMs, disconnectAtMs + 10 * minuteMs + 1_000))
    }

    // --- afterTick -----------------------------------------------------------

    @Test
    fun `afterTick takes the new detail on success`() {
        assertEquals(ticked, afterTick(ApiResult.Success(ticked), current))
    }

    @Test
    fun `afterTick drops the session on a 404`() {
        assertNull(afterTick(ApiResult.Error("Session not found", 404, "SESSION_NOT_FOUND"), current))
    }

    @Test
    fun `afterTick drops the session on a 409`() {
        assertNull(afterTick(ApiResult.Error("Session ended", 409, "SESSION_ENDED"), current))
    }

    @Test
    fun `afterTick keeps the session on a 500`() {
        assertEquals(current, afterTick(ApiResult.Error("Internal error", 500), current))
    }

    @Test
    fun `afterTick keeps the session on a network error`() {
        assertEquals(current, afterTick(ApiResult.Error("Network error: timed out", 0), current))
    }
}
