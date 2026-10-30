package com.dyetracker.menu

import com.dyetracker.api.SessionDetail
import com.dyetracker.session.SESSION_STATUS_RUNNING
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Unit coverage for the Sessions tab's pure helpers (89-10): the dye picker's picks, what the tab
 * shows, its running header and its picked count.
 */
class MenuSessionsTest {

    private val running = SessionDetail(id = 1, status = SESSION_STATUS_RUNNING, startedAt = STARTED_AT)

    private val ended = SessionDetail(id = 1, status = "ended", startedAt = STARTED_AT)

    // --- togglePick ----------------------------------------------------------

    @Test
    fun `a first pick is the only one`() {
        assertEquals(listOf("fossil"), togglePick(emptyList(), "fossil"))
    }

    @Test
    fun `a new pick goes at the end`() {
        assertEquals(listOf("fossil", "holly", "mocha"), togglePick(listOf("fossil", "holly"), "mocha"))
    }

    @Test
    fun `picking a picked dye removes it, keeping the others' order`() {
        assertEquals(listOf("fossil", "mocha"), togglePick(listOf("fossil", "holly", "mocha"), "holly"))
    }

    @Test
    fun `removing the only pick leaves none`() {
        assertEquals(emptyList(), togglePick(listOf("fossil"), "fossil"))
    }

    @Test
    fun `a dye picked again after removing it goes last`() {
        val removed = togglePick(listOf("fossil", "holly", "mocha"), "fossil")

        assertEquals(listOf("holly", "mocha", "fossil"), togglePick(removed, "fossil"))
    }

    // --- sessionsTabState ----------------------------------------------------

    @Test
    fun `unlinked wins over a running session and the picker`() {
        assertEquals(SessionsTabState.UNLINKED, sessionsTabState(linked = false, current = running, picking = true))
        assertEquals(SessionsTabState.UNLINKED, sessionsTabState(linked = false, current = null, picking = false))
    }

    @Test
    fun `a running session shows as running`() {
        assertEquals(SessionsTabState.RUNNING, sessionsTabState(linked = true, current = running, picking = false))
    }

    @Test
    fun `a running session wins over the picker`() {
        assertEquals(SessionsTabState.RUNNING, sessionsTabState(linked = true, current = running, picking = true))
    }

    @Test
    fun `no session is idle`() {
        assertEquals(SessionsTabState.IDLE, sessionsTabState(linked = true, current = null, picking = false))
    }

    @Test
    fun `an ended session is idle`() {
        assertEquals(SessionsTabState.IDLE, sessionsTabState(linked = true, current = ended, picking = false))
    }

    @Test
    fun `the picker shows while no session runs`() {
        assertEquals(SessionsTabState.PICKING, sessionsTabState(linked = true, current = null, picking = true))
        assertEquals(SessionsTabState.PICKING, sessionsTabState(linked = true, current = ended, picking = true))
    }

    // --- sessionsRunningHeader -----------------------------------------------

    @Test
    fun `the running header has the duration since the start`() {
        val nowMs = STARTED_AT + (65 * 60_000L)

        assertEquals("Session running · 1h 5m", sessionsRunningHeader(running, nowMs))
    }

    @Test
    fun `the running header under a minute reads under one minute`() {
        assertEquals("Session running · <1m", sessionsRunningHeader(running, STARTED_AT + 30_000L))
    }

    // --- pickedCountText -----------------------------------------------------

    @Test
    fun `the picked count says how many dyes are picked`() {
        assertEquals("0 picked", pickedCountText(0))
        assertEquals("2 picked", pickedCountText(2))
    }

    private companion object {
        const val STARTED_AT = 1_700_000_000_000L
    }
}
