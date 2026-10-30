package com.dyetracker.youtube

import com.dyetracker.ui.core.Size
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The YouTube HUD panel's size (PBI 83). The video is [BASE_WIDTH_PX] x [BASE_HEIGHT_PX] real pixels
 * at placement scale 1, and never smaller than [MIN_WIDTH_PX] x [MIN_HEIGHT_PX] real pixels, the
 * smallest player YouTube allows.
 */
object YoutubePanelSize {
    /** The video's width in real pixels at placement scale 1. */
    const val BASE_WIDTH_PX = 480

    /** The video's height in real pixels at placement scale 1. */
    const val BASE_HEIGHT_PX = 270

    /** The narrowest player YouTube allows, in real pixels. */
    const val MIN_WIDTH_PX = 356

    /** The shortest player YouTube allows, in real pixels. */
    const val MIN_HEIGHT_PX = 200

    /** The themed frame around the video, in GUI pixels. */
    const val BORDER_GUI_PX = 1

    /** The lowest placement scale: [MIN_WIDTH_PX] wide (and 200.25 tall) at [BASE_WIDTH_PX] x [BASE_HEIGHT_PX]. */
    val MIN_SCALE: Float = MIN_WIDTH_PX.toFloat() / BASE_WIDTH_PX

    /** [scale], raised to [MIN_SCALE] when under it. */
    fun effectiveScale(scale: Float): Float = max(scale, MIN_SCALE)

    /** The video's size in GUI pixels at placement scale 1: the base size over [guiScale], rounded up. */
    fun videoGuiSize(guiScale: Int): Size = Size(
        ceil(BASE_WIDTH_PX.toDouble() / guiScale).toInt(),
        ceil(BASE_HEIGHT_PX.toDouble() / guiScale).toInt(),
    )

    /** The browser's size in real pixels for a [videoGui] video drawn at placement [scale] and [guiScale]. */
    fun browserPixels(videoGui: Size, scale: Float, guiScale: Int): Size {
        val factor = effectiveScale(scale) * guiScale
        return Size((videoGui.width * factor).roundToInt(), (videoGui.height * factor).roundToInt())
    }
}
