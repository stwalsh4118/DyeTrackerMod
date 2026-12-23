package com.dyetracker.session

import com.dyetracker.config.ConfigManager
import com.dyetracker.ui.core.PlacementEditor

/**
 * Write side of the session HUD widget's placement for the generalized edit screen (PBI 89).
 * Delegates to [ConfigManager.sessionPlacements]. The session HUD feature seeds a placement on
 * startup, so the element always exists for transient/visibility updates.
 *
 * The widget is a singleton the user can't delete: [remove] hides it instead, so "Delete" in the
 * edit screen reads as "hide".
 */
object SessionPlacementEditor : PlacementEditor {

    override fun setPlacementTransient(id: String, x: Float, y: Float, scale: Float) {
        ConfigManager.sessionPlacements.updateTransient(id) { it.copy(x = x, y = y, scale = scale) }
    }

    override fun flush() {
        ConfigManager.sessionPlacements.flush()
    }

    override fun setVisible(id: String, visible: Boolean) {
        ConfigManager.sessionPlacements.update(id) { it.copy(visible = visible) }
    }

    override fun remove(id: String) {
        // Singleton widget is not user-deletable; hide it instead of removing the placement.
        setVisible(id, false)
    }
}
