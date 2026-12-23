package com.dyetracker.youtube

import com.dyetracker.config.ConfigManager
import com.dyetracker.ui.core.PlacementEditor

/**
 * Write side of the YouTube HUD panel's placement for the generalized edit screen (PBI 83).
 * Delegates to [ConfigManager.youtubePlacements]. The YouTube feature seeds a placement on
 * startup, so the element always exists for transient/visibility updates.
 *
 * The scale is stored through [YoutubePanelSize.effectiveScale], so scrolling down in the edit
 * screen stops at the smallest player YouTube allows. The panel is a singleton the user can't
 * delete: [remove] hides it instead, so "Delete" in the edit screen reads as "hide".
 */
object YoutubePlacementEditor : PlacementEditor {

    override fun setPlacementTransient(id: String, x: Float, y: Float, scale: Float) {
        val clamped = YoutubePanelSize.effectiveScale(scale)
        ConfigManager.youtubePlacements.updateTransient(id) { it.copy(x = x, y = y, scale = clamped) }
    }

    override fun flush() {
        ConfigManager.youtubePlacements.flush()
    }

    override fun setVisible(id: String, visible: Boolean) {
        ConfigManager.youtubePlacements.update(id) { it.copy(visible = visible) }
    }

    override fun remove(id: String) {
        // Singleton panel is not user-deletable; hide it instead of removing the placement.
        setVisible(id, false)
    }
}
