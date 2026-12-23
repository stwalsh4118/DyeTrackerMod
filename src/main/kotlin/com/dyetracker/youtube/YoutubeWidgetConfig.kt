package com.dyetracker.youtube

import com.dyetracker.ui.core.WidgetPlacement
import kotlinx.serialization.Serializable

/**
 * Persisted placement for the single YouTube HUD panel (PBI 83). Implements [WidgetPlacement] so the
 * generic HUD host and edit screen can position/scale/hide it.
 *
 * There is exactly one panel, so [id] defaults to the stable [YoutubeConstants.WIDGET_ID].
 * Coordinates are fractions of the scaled window (0..1) addressing the panel's center, so placement
 * survives resolution changes.
 */
@Serializable
data class YoutubeWidgetConfig(
    override val id: String = YoutubeConstants.WIDGET_ID,
    override val x: Float = DEFAULT_X,
    override val y: Float = DEFAULT_Y,
    override val scale: Float = DEFAULT_SCALE,
    override val visible: Boolean = true,
) : WidgetPlacement {
    companion object {
        /** Top left, clear of the Spotify widget at the top right. */
        const val DEFAULT_X = 0.2f
        const val DEFAULT_Y = 0.25f
        const val DEFAULT_SCALE = 1.0f
    }
}
