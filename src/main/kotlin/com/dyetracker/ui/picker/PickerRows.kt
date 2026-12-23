package com.dyetracker.ui.picker

import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.dyeprogress.DyeOption

/** How many dye rows the dye picker shows at once. */
const val PICKER_VISIBLE_ROWS = 8

/** The dye picker's shown dye [rows], and how many [more] matches there are beyond them. */
data class PickerRows(val rows: List<DyeOption>, val more: Int)

/**
 * The dye picker's rows for [query] ([DyeCatalog.filter] over [options]): at most [visible]
 * matches, the [picked] dyes first, then the rest, each in the order of [options].
 */
fun pickerRows(query: String, picked: Set<String>, visible: Int, options: List<DyeOption> = DyeCatalog.all): PickerRows {
    val matches = DyeCatalog.filter(query, options)
    val (first, others) = matches.partition { it.dyeId in picked }
    val rows = (first + others).take(visible)
    return PickerRows(rows, matches.size - rows.size)
}
