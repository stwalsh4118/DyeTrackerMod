package com.dyetracker.session

import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionDyeGain
import com.dyetracker.dyeprogress.DyeCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Unit coverage for the grind-session chat text (89-7): the duration (`1h 23m`, `45m`, `<1m`),
 * the stop/status summary (focus dyes, else the top 3 by chance; `no gain yet`; no rate without
 * `perHour`), the start and already-running lines, the replace command, and the `start` argument
 * parser, which (like the dye picker and tab-completion) knows only the 42 catalog dyes, never the
 * retired Fire Sale ones; and the HUD widget's lines (89-9): the local-clock timer, focus or top-3 dye lines with
 * `·` parts, the capped live counter lines, and when the widget shows them or its edit placeholder.
 */
class SessionTextTest {

    private val minuteMs = 60_000L

    /** Every test session starts here; the HUD header runs from it to `nowMs`. */
    private val startedAtMs = 1_000_000L

    private fun gain(
        dyeId: String,
        work: String,
        chance: Double? = null,
        perHour: Double? = null,
    ) = SessionDyeGain(dyeId = dyeId, name = "", color = "", work = work, chance = chance, perHour = perHour)

    private fun detail(
        focusDyes: List<String> = emptyList(),
        dyes: List<SessionDyeGain> = emptyList(),
        profileName: String? = "Apple",
        durationMs: Long = 83 * minuteMs,
        status: String = "ended",
    ) = SessionDetail(
        id = 1,
        profileId = "p1",
        profileName = profileName,
        focusDyes = focusDyes,
        startedAt = startedAtMs,
        status = status,
        durationMs = durationMs,
        dyes = dyes,
    )

    /** The retired Fire Sale dyes: in [DyeCatalog], not in the API's catalog, so no session can focus them. */
    private val retiredDyeIds = listOf(
        "aurora", "black_ice", "lava", "lucky", "ocean", "pastel_sky", "portal", "rose", "snowflake", "warden",
    )

    // --- formatDuration ------------------------------------------------------

    @Test
    fun `formatDuration reads under a minute for zero`() {
        assertEquals("<1m", formatDuration(0))
    }

    @Test
    fun `formatDuration reads under a minute for 59 seconds`() {
        assertEquals("<1m", formatDuration(59_000))
    }

    @Test
    fun `formatDuration shows minutes only under an hour`() {
        assertEquals("45m", formatDuration(45 * minuteMs))
    }

    @Test
    fun `formatDuration shows hours and minutes from an hour`() {
        assertEquals("1h 23m", formatDuration(83 * minuteMs))
    }

    @Test
    fun `formatDuration shows zero minutes on the hour`() {
        assertEquals("2h 0m", formatDuration(120 * minuteMs))
    }

    // --- sessionSummaryLines -------------------------------------------------

    @Test
    fun `summary lists each focus dye with its work, rate and chance`() {
        val lines = sessionSummaryLines(
            detail(
                focusDyes = listOf("bone", "carmine"),
                dyes = listOf(
                    gain("carmine", "40 runs", chance = 0.04, perHour = 29.0),
                    gain("bone", "1,200 skeletons", chance = 0.0004, perHour = 2400.0),
                    gain("livid", "3 completions", chance = 1.5, perHour = 2.0),
                ),
            ),
        )

        assertEquals(
            listOf(
                "Session 1h 23m on Apple",
                "Bone: 1,200 skeletons (2,400/h), +0.00040%",
                "Carmine: 40 runs (29/h), +0.04%",
            ),
            lines,
        )
    }

    @Test
    fun `summary without focus lists the top 3 dyes by chance`() {
        val lines = sessionSummaryLines(
            detail(
                dyes = listOf(
                    gain("bone", "1,200 skeletons", chance = 0.0004, perHour = 2400.0),
                    gain("livid", "3 completions", chance = 1.5, perHour = 2.0),
                    gain("mocha", "10 drops", chance = null, perHour = 7.0),
                    gain("carmine", "40 runs", chance = 0.04, perHour = 29.0),
                ),
            ),
        )

        assertEquals(
            listOf(
                "Session 1h 23m on Apple",
                "Livid: 3 completions (2/h), +1.5%",
                "Carmine: 40 runs (29/h), +0.04%",
                "Bone: 1,200 skeletons (2,400/h), +0.00040%",
            ),
            lines,
        )
    }

    @Test
    fun `summary says no gain yet for a focus dye missing from the gains`() {
        val lines = sessionSummaryLines(detail(focusDyes = listOf("bone"), dyes = emptyList()))

        assertEquals(listOf("Session 1h 23m on Apple", "Bone: no gain yet"), lines)
    }

    @Test
    fun `summary omits the rate when perHour is null`() {
        val lines = sessionSummaryLines(
            detail(focusDyes = listOf("bone"), dyes = listOf(gain("bone", "1,200 skeletons", chance = 0.04))),
        )

        assertEquals("Bone: 1,200 skeletons, +0.04%", lines[1])
    }

    @Test
    fun `summary omits the chance when it is null`() {
        val lines = sessionSummaryLines(
            detail(focusDyes = listOf("mocha"), dyes = listOf(gain("mocha", "10 drops", perHour = 7.0))),
        )

        assertEquals("Mocha: 10 drops (7/h)", lines[1])
    }

    @Test
    fun `summary keeps an unknown dye id as its name`() {
        val lines = sessionSummaryLines(detail(focusDyes = listOf("not_a_dye")))

        assertEquals("not_a_dye: no gain yet", lines[1])
    }

    @Test
    fun `summary header leaves out the profile when it has no name`() {
        val lines = sessionSummaryLines(detail(profileName = null, durationMs = 0))

        assertEquals(listOf("Session <1m"), lines)
    }

    // --- sessionHudLines ------------------------------------------------------

    private fun counter(label: String, gained: Long) = LiveCounter("rng.$label", label, gained)

    @Test
    fun `hud header runs on the local clock from the start`() {
        val lines = sessionHudLines(detail(durationMs = 0), startedAtMs + 83 * minuteMs, emptyList())

        assertEquals(listOf("Session 1h 23m"), lines)
    }

    @Test
    fun `hud lists each focus dye with its work, rate and chance`() {
        val lines = sessionHudLines(
            detail(
                focusDyes = listOf("bone", "carmine"),
                dyes = listOf(
                    gain("carmine", "40 runs", chance = 0.04, perHour = 29.0),
                    gain("bone", "1,200 skeletons", chance = 0.0004, perHour = 2400.4),
                    gain("livid", "3 completions", chance = 1.5, perHour = 2.0),
                ),
            ),
            startedAtMs + 45 * minuteMs,
            emptyList(),
        )

        assertEquals(
            listOf(
                "Session 45m",
                "Bone: 1,200 skeletons · 2,400/h · +0.00040%",
                "Carmine: 40 runs · 29/h · +0.04%",
            ),
            lines,
        )
    }

    @Test
    fun `hud leaves out the null parts of a focus dye`() {
        val lines = sessionHudLines(
            detail(
                focusDyes = listOf("bone", "mocha"),
                dyes = listOf(
                    gain("bone", "1,200 skeletons", chance = 0.04),
                    gain("mocha", "10 drops", perHour = 7.0),
                ),
            ),
            startedAtMs,
            emptyList(),
        )

        assertEquals(listOf("Session <1m", "Bone: 1,200 skeletons · +0.04%", "Mocha: 10 drops · 7/h"), lines)
    }

    @Test
    fun `hud says no gain yet for a focus dye missing from the gains`() {
        val lines = sessionHudLines(detail(focusDyes = listOf("bone")), startedAtMs, emptyList())

        assertEquals(listOf("Session <1m", "Bone: no gain yet"), lines)
    }

    @Test
    fun `hud without focus lists the top 3 dyes by chance`() {
        val lines = sessionHudLines(
            detail(
                dyes = listOf(
                    gain("bone", "1,200 skeletons", chance = 0.0004, perHour = 2400.0),
                    gain("livid", "3 completions", chance = 1.5, perHour = 2.0),
                    gain("mocha", "10 drops", chance = null, perHour = 7.0),
                    gain("carmine", "40 runs", chance = 0.04, perHour = 29.0),
                ),
            ),
            startedAtMs,
            emptyList(),
        )

        assertEquals(
            listOf(
                "Session <1m",
                "Livid: 3 completions · 2/h · +1.5%",
                "Carmine: 40 runs · 29/h · +0.04%",
                "Bone: 1,200 skeletons · 2,400/h · +0.00040%",
            ),
            lines,
        )
    }

    @Test
    fun `hud lists live counters after the dyes, at most four`() {
        val lines = sessionHudLines(
            detail(focusDyes = listOf("bone")),
            startedAtMs,
            listOf(counter("A", 5), counter("B", 4), counter("C", 3), counter("D", 2), counter("E", 1)),
        )

        assertEquals(
            listOf("Session <1m", "Bone: no gain yet", "A +5", "B +4", "C +3", "D +2"),
            lines,
        )
        assertEquals(SESSION_HUD_MAX_COUNTER_LINES, lines.size - 2)
    }

    @Test
    fun `hud hides counters with no gain`() {
        val lines = sessionHudLines(detail(), startedAtMs, listOf(counter("A", 0), counter("B", 2)))

        assertEquals(listOf("Session <1m", "B +2"), lines)
    }

    // --- sessionWidgetLines --------------------------------------------------

    private val running = CurrentSession(detail(status = SESSION_STATUS_RUNNING, focusDyes = listOf("bone")), emptyMap())

    @Test
    fun `widget shows the hud lines while a session runs`() {
        val lines = sessionWidgetLines(running, visible = true, editing = false, nowMs = startedAtMs) {
            listOf(counter("A", 1))
        }

        assertEquals(listOf("Session <1m", "Bone: no gain yet", "A +1"), lines)
    }

    @Test
    fun `widget shows nothing with no running session outside the edit screen`() {
        assertEquals(emptyList(), sessionWidgetLines(null, visible = true, editing = false, nowMs = 0) { emptyList() })
        assertEquals(
            emptyList(),
            sessionWidgetLines(CurrentSession(detail(status = "ended"), emptyMap()), visible = true, editing = false, nowMs = 0) { emptyList() },
        )
    }

    @Test
    fun `widget shows the placeholder in the edit screen with no running session`() {
        val lines = sessionWidgetLines(null, visible = true, editing = true, nowMs = 0) { emptyList() }

        assertEquals(listOf("Session 0m", "Focus dyes show here"), lines)
    }

    @Test
    fun `a hidden widget shows nothing outside the edit screen`() {
        assertEquals(emptyList(), sessionWidgetLines(running, visible = false, editing = false, nowMs = startedAtMs) { emptyList() })
    }

    @Test
    fun `a hidden widget still shows in the edit screen so it can be shown again`() {
        val lines = sessionWidgetLines(running, visible = false, editing = true, nowMs = startedAtMs) { emptyList() }

        assertEquals(listOf("Session <1m", "Bone: no gain yet"), lines)
    }

    // --- start / running / replace -------------------------------------------

    @Test
    fun `started text names the profile`() {
        assertEquals("Session started on Apple", sessionStartedText("Apple", emptyList()))
    }

    @Test
    fun `started text lists the focus dyes by name`() {
        assertEquals(
            "Session started on Apple — focus: Bone, Carmine",
            sessionStartedText("Apple", listOf("bone", "carmine")),
        )
    }

    @Test
    fun `running text shows the duration when known`() {
        assertEquals("A session is already running (45m).", sessionRunningText(45 * minuteMs))
    }

    @Test
    fun `running text has no duration when unknown`() {
        assertEquals("A session is already running.", sessionRunningText(null))
    }

    @Test
    fun `replace command carries the same dye ids`() {
        assertEquals("/dyetracker session replace bone carmine", sessionReplaceCommand(listOf("bone", "carmine")))
    }

    @Test
    fun `replace command without focus has no trailing space`() {
        assertEquals("/dyetracker session replace", sessionReplaceCommand(emptyList()))
    }

    // --- parseFocusArg -------------------------------------------------------

    @Test
    fun `parseFocusArg drops repeats and keeps the typed order`() {
        assertEquals(FocusArg.Dyes(listOf("bone", "carmine")), parseFocusArg("bone carmine bone"))
    }

    @Test
    fun `parseFocusArg reports the first unknown id`() {
        assertEquals(FocusArg.Unknown("nope"), parseFocusArg("bone nope carmine zilch"))
    }

    @Test
    fun `parseFocusArg reads blank input as no focus`() {
        assertEquals(FocusArg.Dyes(emptyList()), parseFocusArg("   "))
    }

    @Test
    fun `parseFocusArg tolerates extra whitespace`() {
        assertEquals(FocusArg.Dyes(listOf("bone", "carmine")), parseFocusArg("  bone   carmine "))
    }

    @Test
    fun `parseFocusArg rejects every retired Fire Sale dye`() {
        retiredDyeIds.forEach { id ->
            assertEquals(FocusArg.Unknown(id), parseFocusArg("bone $id"), "retired dye $id")
        }
    }

    // --- SESSION_FOCUS_DYES --------------------------------------------------

    @Test
    fun `the retired Fire Sale dyes are in the dye catalog`() {
        val catalogIds = DyeCatalog.all.map { it.dyeId }.toSet()
        assertTrue(catalogIds.containsAll(retiredDyeIds), "Not in DyeCatalog: ${retiredDyeIds - catalogIds}")
    }

    @Test
    fun `a session can focus the 42 catalog dyes and no retired one`() {
        val ids = SESSION_FOCUS_DYES.map { it.dyeId }
        assertEquals(42, ids.size)
        assertEquals(emptyList(), ids.filter { it in retiredDyeIds })
    }

    // --- focusWordStart ------------------------------------------------------

    @Test
    fun `focusWordStart is zero for the first word`() {
        assertEquals(0, focusWordStart("bo"))
    }

    @Test
    fun `focusWordStart points past the last space`() {
        assertEquals(5, focusWordStart("bone ca"))
        assertEquals(5, focusWordStart("bone "))
    }
}
