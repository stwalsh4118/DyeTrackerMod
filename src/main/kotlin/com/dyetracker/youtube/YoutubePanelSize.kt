package com.dyetracker.youtube

import com.dyetracker.ui.core.Rect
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

    /** The bar above the frame that drags the panel in the HUD edit screen, in GUI pixels (task 83-10). */
    const val GRAB_BAR_GUI_PX = 10

    /** The frame on both sides of one axis. */
    private const val BORDERS = 2 * BORDER_GUI_PX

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

    /**
     * The grab bar's height in panel-local GUI pixels, before the placement [scale]: [GRAB_BAR_GUI_PX],
     * raised under scale 1 (to [GRAB_BAR_GUI_PX] over [effectiveScale], rounded up) so the bar is never
     * under [GRAB_BAR_GUI_PX] on screen. The edit screen draws its label unscaled, and it must stay on
     * the bar, off the video.
     */
    fun grabBarHeight(scale: Float): Int = max(GRAB_BAR_GUI_PX, ceil(GRAB_BAR_GUI_PX / effectiveScale(scale)).toInt())

    /**
     * The panel's size in GUI pixels before the placement [scale]: the video plus its frame, and the
     * [grabBarHeight] bar on top when [grabBar] (the HUD edit screen).
     */
    fun panelGuiSize(guiScale: Int, scale: Float, grabBar: Boolean): Size {
        val video = videoGuiSize(guiScale)
        return Size(video.width + BORDERS, video.height + BORDERS + barHeight(scale, grabBar))
    }

    /** The video's rect inside the panel, in panel-local GUI pixels before the placement [scale]: inside the frame, below the bar. */
    fun videoArea(guiScale: Int, scale: Float, grabBar: Boolean): Rect {
        val video = videoGuiSize(guiScale)
        return Rect(BORDER_GUI_PX, barHeight(scale, grabBar) + BORDER_GUI_PX, video.width, video.height)
    }

    /**
     * The browser pixel under a point [videoX], [videoY] GUI pixels from the video's top-left, before
     * the placement [scale]: times [effectiveScale] and [guiScale], rounded.
     */
    fun localToBrowserPx(videoX: Double, videoY: Double, scale: Float, guiScale: Int): Pair<Int, Int> {
        val factor = effectiveScale(scale).toDouble() * guiScale
        return (videoX * factor).roundToInt() to (videoY * factor).roundToInt()
    }

    private fun barHeight(scale: Float, grabBar: Boolean): Int = if (grabBar) grabBarHeight(scale) else 0
}
