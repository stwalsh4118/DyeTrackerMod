package com.dyetracker.session

import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionDyeGain
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.dyeprogress.DyeOption
import com.dyetracker.dyeprogress.rotationPercentText
import com.dyetracker.ui.theme.themeDyeOptions
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/*
 * Chat text for grind sessions (PBI 89): the duration, the stop/status summary, the start and
 * already-running lines, and the `start` argument parser; and the session HUD widget's lines. Pure,
 * so it is unit-tested without a client.
 */

private const val MINUTES_PER_HOUR = 60L

/** A duration under one minute. */
private const val UNDER_A_MINUTE_TEXT = "<1m"

/** A focus dye the session has no gain for yet. */
private const val NO_GAIN_TEXT = "no gain yet"

/** Separates the parts of a HUD dye line. */
private const val HUD_PART_SEPARATOR = " · "

/** The HUD widget's lines in the edit screen with no session running, so it can be placed. */
private val SESSION_HUD_PLACEHOLDER_LINES = listOf("Session 0m", "Focus dyes show here")

/** Splits the `start` argument into dye ids. */
private val FOCUS_SEPARATOR = Regex("\\s+")

/**
 * The dyes a session can focus, as the Sessions tab's picker and the `start` / `replace`
 * tab-completion offer them and [parseFocusArg] accepts them: the 42 catalog dyes the API takes
 * ([themeDyeOptions], the [DyeCatalog] dyes in `DYE_DEFINITIONS`), never a retired Fire Sale dye,
 * which the API would refuse with a 400.
 */
val SESSION_FOCUS_DYES: List<DyeOption> by lazy { themeDyeOptions() }

/** The ids of [SESSION_FOCUS_DYES], [parseFocusArg]'s known ids. */
private val SESSION_FOCUS_DYE_IDS: Set<String> by lazy { SESSION_FOCUS_DYES.mapTo(HashSet()) { it.dyeId } }

/**
 * [ms] as hours and minutes, rounded down: `1h 23m` from an hour, `45m` under it, `<1m` under a
 * minute.
 */
fun formatDuration(ms: Long): String {
    val totalMinutes = TimeUnit.MILLISECONDS.toMinutes(ms)
    if (totalMinutes < 1) return UNDER_A_MINUTE_TEXT
    val hours = totalMinutes / MINUTES_PER_HOUR
    val minutes = totalMinutes % MINUTES_PER_HOUR
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

/**
 * The stop/status summary for [detail]: `Session <duration> on <profile>` (without the profile
 * when it has no name), then a line per focus dye, or with no focus the top
 * [SESSION_SUMMARY_TOP_DYES] gains by chance. A focus dye with no gain reads `<Name>: no gain yet`.
 */
fun sessionSummaryLines(detail: SessionDetail): List<String> {
    val header = "Session ${formatDuration(detail.durationMs)}" + (detail.profileName?.let { " on $it" } ?: "")
    return listOf(header) + dyeLines(detail, ::gainLine)
}

/**
 * The HUD widget's lines for the running [detail] at [nowMs]: `Session <duration>` from its start
 * on the local clock, then the dyes as in [sessionSummaryLines] but as [hudGainLine]s, then each of
 * [live] that gained, `<label> +<gained>`, at most [SESSION_HUD_MAX_COUNTER_LINES].
 */
fun sessionHudLines(detail: SessionDetail, nowMs: Long, live: List<LiveCounter>): List<String> {
    val header = "Session ${formatDuration(nowMs - detail.startedAt)}"
    val counterLines = live
        .filter { it.gained > 0 }
        .take(SESSION_HUD_MAX_COUNTER_LINES)
        .map { counterGainText(it.label, it.gained) }
    return listOf(header) + dyeLines(detail, ::hudGainLine) + counterLines
}

/**
 * What the HUD widget draws: [sessionHudLines] while [session]'s detail runs and its placement is
 * [visible] (or [editing], so a hidden widget can be shown again), with [live] asked only then; else
 * the [SESSION_HUD_PLACEHOLDER_LINES] in the edit screen, so it can be placed with no session; else
 * nothing.
 */
fun sessionWidgetLines(
    session: CurrentSession?,
    visible: Boolean,
    editing: Boolean,
    nowMs: Long,
    live: (CurrentSession) -> List<LiveCounter>,
): List<String> = when {
    session != null && session.detail.status == SESSION_STATUS_RUNNING && (visible || editing) ->
        sessionHudLines(session.detail, nowMs, live(session))
    editing -> SESSION_HUD_PLACEHOLDER_LINES
    else -> emptyList()
}

/**
 * A line per focus dye of [detail] in [line]'s form (`<Name>: no gain yet` without a gain), or with
 * no focus the top [SESSION_SUMMARY_TOP_DYES] gains by chance.
 */
private fun dyeLines(detail: SessionDetail, line: (SessionDyeGain) -> String): List<String> =
    if (detail.focusDyes.isNotEmpty()) {
        val gains = detail.dyes.associateBy { it.dyeId }
        detail.focusDyes.map { dyeId -> gains[dyeId]?.let(line) ?: noGainLine(dyeId) }
    } else {
        detail.dyes
            .sortedByDescending { it.chance ?: Double.NEGATIVE_INFINITY }
            .take(SESSION_SUMMARY_TOP_DYES)
            .map(line)
    }

/** A focus dye [dyeId] the session has no gain for: `<Name>: no gain yet`. */
internal fun noGainLine(dyeId: String): String = "${DyeCatalog.displayNameOr(dyeId)}: $NO_GAIN_TEXT"

/**
 * One gain as `<Name>: <work> (<perHour>/h), +<chance>`; the rate is left out without
 * [SessionDyeGain.perHour] and the chance without [SessionDyeGain.chance]. The chance reads like
 * the dye progress widget's rotation line ([rotationPercentText]).
 */
private fun gainLine(gain: SessionDyeGain): String {
    val rate = gain.perHour?.let { " (${perHourText(it)}/h)" } ?: ""
    val chance = gain.chance?.let { ", +${rotationPercentText(it)}" } ?: ""
    return "${DyeCatalog.displayNameOr(gain.dyeId)}: ${gain.work}$rate$chance"
}

/**
 * One gain on the HUD as `<Name>: <work> · <perHour>/h · +<chance>`, leaving out a part it has
 * none of (`<Name>: no gain yet` with none at all).
 */
internal fun hudGainLine(gain: SessionDyeGain): String {
    val parts = listOfNotNull(
        gain.work.ifEmpty { null },
        gain.perHour?.let { "${perHourText(it)}/h" },
        gain.chance?.let { "+${rotationPercentText(it)}" },
    )
    return "${DyeCatalog.displayNameOr(gain.dyeId)}: ${parts.ifEmpty { listOf(NO_GAIN_TEXT) }.joinToString(HUD_PART_SEPARATOR)}"
}

/** One counter's gain as the HUD shows it: `<label> +<gained>`. */
internal fun counterGainText(label: String, gained: Long): String = "$label +$gained"

/** A rate per hour with thousands separators and no decimals (`2,400`). */
private fun perHourText(perHour: Double): String = String.format(Locale.ROOT, "%,d", perHour.roundToLong())

/** The start confirmation: `Session started on <profile>`, then ` — focus: <names>` with focus dyes. */
fun sessionStartedText(profileName: String, focus: List<String>): String {
    val focusText = if (focus.isEmpty()) "" else " — focus: ${focus.joinToString(", ") { DyeCatalog.displayNameOr(it) }}"
    return "Session started on $profileName$focusText"
}

/**
 * A start blocked by a running session: `A session is already running (<duration>).`, or
 * `A session is already running.` when [durationMs] is unknown.
 */
fun sessionRunningText(durationMs: Long?): String =
    if (durationMs == null) "A session is already running." else "A session is already running (${formatDuration(durationMs)})."

/** The command that ends the running session and starts one on the same [focus] dye ids. */
fun sessionReplaceCommand(focus: List<String>): String =
    (listOf("$SESSION_COMMAND $SESSION_REPLACE_SUBCOMMAND") + focus).joinToString(" ")

/** The `start` / `replace` argument, parsed. */
sealed interface FocusArg {
    /** Every id is a known dye: [ids], repeats dropped, in the order typed (empty for no focus). */
    data class Dyes(val ids: List<String>) : FocusArg

    /** [id] is the first word that isn't a known dye. */
    data class Unknown(val id: String) : FocusArg
}

/**
 * Parse the space-separated dye ids in [raw] against [knownIds] (by default the dyes a session can
 * focus, [SESSION_FOCUS_DYES]). Blank input is no focus.
 */
fun parseFocusArg(raw: String, knownIds: Set<String> = SESSION_FOCUS_DYE_IDS): FocusArg {
    val ids = raw.trim().split(FOCUS_SEPARATOR).filter { it.isNotEmpty() }.distinct()
    ids.firstOrNull { it !in knownIds }?.let { return FocusArg.Unknown(it) }
    return FocusArg.Dyes(ids)
}

/** Where the last word of the `start` argument [text] begins: the dye id being typed. */
fun focusWordStart(text: String): Int = text.lastIndexOf(' ') + 1
