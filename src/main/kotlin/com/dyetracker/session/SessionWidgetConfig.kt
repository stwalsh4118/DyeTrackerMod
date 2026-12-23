package com.dyetracker.session

import com.dyetracker.ui.core.WidgetPlacement
import kotlinx.serialization.Serializable

/**
 * Persisted placement for the single session HUD widget (PBI 89). Implements [WidgetPlacement] so
 * the generic HUD host and edit screen can position/scale/hide it.
 *
 * There is exactly one session widget, so [id] defaults to the stable [SESSION_WIDGET_ID].
 * Coordinates are fractions of the scaled window (0..1) addressing the widget's center, so
 * placement survives resolution changes.
 */
@Serializable
data class SessionWidgetConfig(
    override val id: String = SESSION_WIDGET_ID,
    override val x: Float = DEFAULT_X,
    override val y: Float = DEFAULT_Y,
    override val scale: Float = DEFAULT_SCALE,
    override val visible: Boolean = true,
) : WidgetPlacement {
    companion object {
        /** Near the left edge, below the YouTube panel's default place and above the chat. */
        const val DEFAULT_X = 0.15f
        const val DEFAULT_Y = 0.55f
        const val DEFAULT_SCALE = 1.0f
    }
}
