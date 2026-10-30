package com.dyetracker.session

import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionDyeGain
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Unit coverage for the grind-session chat text (89-7): the duration (`1h 23m`, `45m`, `<1m`),
 * the stop/status summary (focus dyes, else the top 3 by chance; `no gain yet`; no rate without
 * `perHour`), the start and already-running lines, the replace command, and the `start` argument
 * parser.
 */
class SessionTextTest {

    private val minuteMs = 60_000L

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
    ) = SessionDetail(
        id = 1,
        profileId = "p1",
        profileName = profileName,
        focusDyes = focusDyes,
        status = "ended",
        durationMs = durationMs,
        dyes = dyes,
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
