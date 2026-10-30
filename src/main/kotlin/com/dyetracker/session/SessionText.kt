package com.dyetracker.session

import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionDyeGain
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.dyeprogress.rotationPercentText
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/*
 * Chat text for grind sessions (PBI 89): the duration, the stop/status summary, the start and
 * already-running lines, and the `start` argument parser. Pure, so it is unit-tested without a
 * client.
 */

private const val MINUTES_PER_HOUR = 60L

/** A duration under one minute. */
private const val UNDER_A_MINUTE_TEXT = "<1m"

/** A focus dye the session has no gain for yet. */
private const val NO_GAIN_TEXT = "no gain yet"

/** Splits the `start` argument into dye ids. */
private val FOCUS_SEPARATOR = Regex("\\s+")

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
    val dyeLines = if (detail.focusDyes.isNotEmpty()) {
        val gains = detail.dyes.associateBy { it.dyeId }
        detail.focusDyes.map { dyeId -> gains[dyeId]?.let(::gainLine) ?: "${DyeCatalog.displayNameOr(dyeId)}: $NO_GAIN_TEXT" }
    } else {
        detail.dyes
            .sortedByDescending { it.chance ?: Double.NEGATIVE_INFINITY }
            .take(SESSION_SUMMARY_TOP_DYES)
            .map(::gainLine)
    }
    return listOf(header) + dyeLines
}

/**
 * One gain as `<Name>: <work> (<perHour>/h), +<chance>`; the rate is left out without
 * [SessionDyeGain.perHour] and the chance without [SessionDyeGain.chance]. The chance reads like
 * the dye progress widget's rotation line ([rotationPercentText]).
 */
private fun gainLine(gain: SessionDyeGain): String {
    val rate = gain.perHour?.let { " (${String.format(Locale.ROOT, "%,d", it.roundToLong())}/h)" } ?: ""
    val chance = gain.chance?.let { ", +${rotationPercentText(it)}" } ?: ""
    return "${DyeCatalog.displayNameOr(gain.dyeId)}: ${gain.work}$rate$chance"
}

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
 * Parse the space-separated dye ids in [raw] against [knownIds] (by default every
 * [DyeCatalog] id). Blank input is no focus.
 */
fun parseFocusArg(raw: String, knownIds: Set<String> = DyeCatalog.all.mapTo(HashSet()) { it.dyeId }): FocusArg {
    val ids = raw.trim().split(FOCUS_SEPARATOR).filter { it.isNotEmpty() }.distinct()
    ids.firstOrNull { it !in knownIds }?.let { return FocusArg.Unknown(it) }
    return FocusArg.Dyes(ids)
}

/** Where the last word of the `start` argument [text] begins: the dye id being typed. */
fun focusWordStart(text: String): Int = text.lastIndexOf(' ') + 1
