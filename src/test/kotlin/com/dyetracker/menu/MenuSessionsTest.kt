package com.dyetracker.menu

import com.dyetracker.api.SessionCounterGain
import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionDyeGain
import com.dyetracker.api.SessionListResponse
import com.dyetracker.api.SessionSummary
import com.dyetracker.session.SESSION_DELETE_CONFIRM_MS
import com.dyetracker.session.SESSION_STATUS_RUNNING
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Unit coverage for the Sessions tab's pure helpers (89-10): the dye picker's picks, what the tab
 * shows, its running header and its picked count; and (89-11) the past sessions: which are listed,
 * a row's text, the detail's header, its focus-first sections, the delete confirm's window and a
 * deleted session dropped from a loaded page.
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

    // --- listedSessions -------------------------------------------------------

    @Test
    fun `the running session is not listed, the others keep their order`() {
        val sessions = listOf(
            summary(id = 3, status = SESSION_STATUS_RUNNING),
            summary(id = 2, status = "finalizing"),
            summary(id = 1, status = "ended"),
        )

        assertEquals(listOf(2L, 1L), listedSessions(sessions).map { it.id })
    }

    @Test
    fun `no sessions lists none`() {
        assertEquals(emptyList(), listedSessions(emptyList()))
    }

    // --- withoutSession ------------------------------------------------------

    @Test
    fun `a deleted session is dropped from its page, the others and the next page kept`() {
        val page = SessionListResponse(
            sessions = listOf(summary(id = 3, status = "ended"), summary(id = 2, status = "ended"), summary(id = 1, status = "ended")),
            nextBefore = NEXT_BEFORE,
        )

        val pruned = withoutSession(page, 2)

        assertEquals(listOf(3L, 1L), pruned.sessions.map { it.id })
        assertEquals(NEXT_BEFORE, pruned.nextBefore)
    }

    @Test
    fun `a page without the deleted session is unchanged`() {
        val page = SessionListResponse(sessions = listOf(summary(id = 3, status = "ended")), nextBefore = null)

        assertEquals(page, withoutSession(page, 9))
    }

    @Test
    fun `an empty page stays empty`() {
        assertEquals(SessionListResponse(), withoutSession(SessionListResponse(), 1))
    }

    // --- sessionRowText ------------------------------------------------------

    @Test
    fun `a row has the start, duration, profile and focus names`() {
        val row = summary(profileName = "Apple", focusDyes = listOf("bone", "fossil"), durationMs = 65 * MINUTE_MS)

        assertEquals("Oct 26 14:05  1h 5m  Apple  Bone, Fossil", sessionRowText(row, UTC))
    }

    @Test
    fun `a row without focus dyes says all dyes`() {
        val row = summary(profileName = "Apple", focusDyes = emptyList(), durationMs = 65 * MINUTE_MS)

        assertEquals("Oct 26 14:05  1h 5m  Apple  All dyes", sessionRowText(row, UTC))
    }

    @Test
    fun `a row without a profile name leaves the profile out`() {
        val row = summary(profileName = null, focusDyes = listOf("mocha"), durationMs = 45 * MINUTE_MS)

        assertEquals("Oct 26 14:05  45m  Mocha", sessionRowText(row, UTC))
    }

    @Test
    fun `a row without a profile name or focus dyes`() {
        val row = summary(profileName = null, focusDyes = emptyList(), durationMs = 30_000L)

        assertEquals("Oct 26 14:05  <1m  All dyes", sessionRowText(row, UTC))
    }

    @Test
    fun `a row's start is in the zone given`() {
        val row = summary(profileName = "Apple", focusDyes = emptyList(), durationMs = 65 * MINUTE_MS)

        assertEquals("Oct 26 10:05  1h 5m  Apple  All dyes", sessionRowText(row, ZoneId.of("America/New_York")))
    }

    @Test
    fun `a row names an unknown focus dye by its id`() {
        val row = summary(profileName = "Apple", focusDyes = listOf("not_a_dye"), durationMs = 65 * MINUTE_MS)

        assertEquals("Oct 26 14:05  1h 5m  Apple  not_a_dye", sessionRowText(row, UTC))
    }

    // --- sessionDetailHeader -------------------------------------------------

    @Test
    fun `the detail header has the start to the end, the duration and the profile`() {
        val detail = detail(endedAt = SESSION_START + 65 * MINUTE_MS, durationMs = 65 * MINUTE_MS)

        assertEquals("Oct 26 14:05–15:10 · 1h 5m · Apple", sessionDetailHeader(detail, UTC))
    }

    @Test
    fun `the detail header without a profile name leaves the profile out`() {
        val detail = detail(profileName = null, endedAt = SESSION_START + 65 * MINUTE_MS, durationMs = 65 * MINUTE_MS)

        assertEquals("Oct 26 14:05–15:10 · 1h 5m", sessionDetailHeader(detail, UTC))
    }

    @Test
    fun `the detail header without an end runs to the start plus the duration`() {
        val detail = detail(endedAt = null, durationMs = 20 * MINUTE_MS)

        assertEquals("Oct 26 14:05–14:25 · 20m · Apple", sessionDetailHeader(detail, UTC))
    }

    // --- detailSections ------------------------------------------------------

    @Test
    fun `focus dyes come first in focus order, the others after`() {
        val detail = detail(
            focusDyes = listOf("mocha", "bone"),
            dyes = listOf(gain("bone", "1,200 skeletons"), gain("fossil", "40 excavations"), gain("mocha", "10 drops")),
        )

        val sections = detailSections(detail)

        assertEquals(listOf(DyeLine("mocha", "Mocha: 10 drops"), DyeLine("bone", "Bone: 1,200 skeletons")), sections.focus)
        assertEquals(listOf(DyeLine("fossil", "Fossil: 40 excavations")), sections.also)
        assertTrue(sections.collapsible)
    }

    @Test
    fun `dye lines read like the session HUD's`() {
        val detail = detail(focusDyes = emptyList(), dyes = listOf(gain("bone", "1,200 skeletons", chance = 0.04, perHour = 2400.0)))

        assertEquals(listOf(DyeLine("bone", "Bone: 1,200 skeletons · 2,400/h · +0.04%")), detailSections(detail).also)
    }

    @Test
    fun `a focus dye without a gain says no gain yet`() {
        val detail = detail(focusDyes = listOf("holly", "bone"), dyes = listOf(gain("bone", "1,200 skeletons")))

        val sections = detailSections(detail)

        assertEquals(listOf(DyeLine("holly", "Holly: no gain yet"), DyeLine("bone", "Bone: 1,200 skeletons")), sections.focus)
        assertEquals(emptyList(), sections.also)
        assertTrue(sections.collapsible)
    }

    @Test
    fun `focus dyes are never also listed under also gained`() {
        val detail = detail(
            focusDyes = listOf("bone", "fossil"),
            dyes = listOf(gain("fossil", "40 excavations"), gain("mocha", "10 drops"), gain("bone", "1,200 skeletons")),
        )

        val also = detailSections(detail).also

        assertEquals(listOf("mocha"), also.map { it.dyeId })
    }

    @Test
    fun `without focus every dye is listed in the API's order and nothing collapses`() {
        val detail = detail(
            focusDyes = emptyList(),
            dyes = listOf(gain("fossil", "40 excavations"), gain("bone", "1,200 skeletons")),
        )

        val sections = detailSections(detail)

        assertEquals(emptyList(), sections.focus)
        assertEquals(listOf("fossil", "bone"), sections.also.map { it.dyeId })
        assertFalse(sections.collapsible)
    }

    @Test
    fun `counters are labelled like the HUD's live counters, in the API's order`() {
        val detail = detail(
            counters = listOf(
                SessionCounterGain("rng.fossilDye.excavations", 3.0),
                SessionCounterGain("slayer.zombie.xp", 1500.0),
            ),
        )

        assertEquals(
            listOf(
                CounterLine("rng.fossilDye.excavations", "Fossil Dye excavations +3"),
                CounterLine("slayer.zombie.xp", "Zombie xp +1500"),
            ),
            detailSections(detail).counters,
        )
    }

    @Test
    fun `a session with no gains has empty sections`() {
        val sections = detailSections(detail(focusDyes = emptyList()))

        assertEquals(DetailSections(emptyList(), emptyList(), emptyList(), collapsible = false), sections)
    }

    // --- alsoGainedText ------------------------------------------------------

    @Test
    fun `the also gained toggle counts the lines it hides`() {
        assertEquals("Also gained (3)", alsoGainedText(3))
        assertEquals("Also gained (0)", alsoGainedText(0))
    }

    // --- deleteConfirmPending ------------------------------------------------

    @Test
    fun `the delete confirm is pending right after the first click`() {
        assertTrue(deleteConfirmPending(armedAtMs = ARMED_AT, nowMs = ARMED_AT))
    }

    @Test
    fun `the delete confirm is still pending at 2,9 seconds`() {
        assertTrue(deleteConfirmPending(armedAtMs = ARMED_AT, nowMs = ARMED_AT + 2_900L))
    }

    @Test
    fun `the delete confirm resets at 3 seconds`() {
        assertEquals(3_000L, SESSION_DELETE_CONFIRM_MS)
        assertFalse(deleteConfirmPending(armedAtMs = ARMED_AT, nowMs = ARMED_AT + SESSION_DELETE_CONFIRM_MS))
    }

    @Test
    fun `the delete confirm is not pending when never armed`() {
        assertFalse(deleteConfirmPending(armedAtMs = null, nowMs = ARMED_AT))
    }

    @Test
    fun `the delete confirm is not pending for a clock that went back`() {
        assertFalse(deleteConfirmPending(armedAtMs = ARMED_AT, nowMs = ARMED_AT - 1L))
    }

    private fun summary(
        id: Long = 1,
        status: String = "ended",
        profileName: String? = "Apple",
        focusDyes: List<String> = emptyList(),
        durationMs: Long = 0,
    ) = SessionSummary(
        id = id,
        profileId = "p1",
        profileName = profileName,
        focusDyes = focusDyes,
        startedAt = SESSION_START,
        endedAt = SESSION_START + durationMs,
        status = status,
        durationMs = durationMs,
    )

    private fun detail(
        profileName: String? = "Apple",
        focusDyes: List<String> = listOf("bone"),
        endedAt: Long? = SESSION_START + MINUTE_MS,
        durationMs: Long = MINUTE_MS,
        dyes: List<SessionDyeGain> = emptyList(),
        counters: List<SessionCounterGain> = emptyList(),
    ) = SessionDetail(
        id = 1,
        profileId = "p1",
        profileName = profileName,
        focusDyes = focusDyes,
        startedAt = SESSION_START,
        endedAt = endedAt,
        status = "ended",
        durationMs = durationMs,
        dyes = dyes,
        counters = counters,
    )

    private fun gain(dyeId: String, work: String, chance: Double? = null, perHour: Double? = null) =
        SessionDyeGain(dyeId = dyeId, work = work, chance = chance, perHour = perHour)

    private companion object {
        const val STARTED_AT = 1_700_000_000_000L

        const val MINUTE_MS = 60_000L

        /** When the delete confirm armed in its tests. */
        const val ARMED_AT = 5_000_000L

        /** The `before` of the page after the one a deleted session is dropped from. */
        const val NEXT_BEFORE = 1_600_000_000_000L

        val UTC: ZoneId = ZoneId.of("UTC")

        /** 2026-10-26 14:05 UTC, when the past-session tests' sessions start. */
        val SESSION_START: Long = ZonedDateTime.of(2026, 10, 26, 14, 5, 0, 0, UTC).toInstant().toEpochMilli()
    }
}
