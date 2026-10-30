package com.dyetracker.youtube

import com.dyetracker.client.currentScreen
import com.dyetracker.client.showScreen
import com.dyetracker.config.ConfigManager
import com.dyetracker.menu.MenuOpenRequest
import com.dyetracker.ui.edit.WidgetEditScreen
import com.dyetracker.ui.hud.HudWidgetEntry
import com.dyetracker.ui.hud.HudWidgetRegistry
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft

/**
 * Wires the YouTube HUD panel into the UI toolkit (PBI 83). Registers a [HudWidgetRegistry]
 * provider that, each frame, draws the browser as a [YoutubePanelWidget] at the single
 * [YoutubeWidgetConfig] placement, with [YoutubePlacementEditor], so the panel gets drag-to-move,
 * scroll-to-scale, visibility toggle, F1-hide, bounce and persisted placement from the toolkit.
 * Its bounce corner hits make no particle burst, as nothing may draw over the video. In the HUD edit
 * screen the video takes the mouse ([YoutubeEditRegion]) and the panel drags by its grab bar.
 *
 * Nothing is drawn while YouTube is off, or while the control screen ([YoutubeScreen]) is open: the
 * screen shows the same browser enlarged, and the panel takes it back when the screen closes.
 */
object YoutubeHudFeature {

    private val editRequest = MenuOpenRequest()

    /**
     * Seed the placement (so edit mode and `toggle` have a target) and register the HUD provider
     * and the tick listener that opens a requested edit screen. Call once at client init.
     */
    fun register() {
        if (ConfigManager.youtubePlacements.all().isEmpty()) {
            ConfigManager.youtubePlacements.add(YoutubeWidgetConfig())
        }
        HudWidgetRegistry.register {
            val client = Minecraft.getInstance()
            if (!ConfigManager.isYoutubeEnabled() || client.currentScreen() is YoutubeScreen) {
                emptyList()
            } else {
                val placement = ConfigManager.youtubePlacements.all().firstOrNull() ?: YoutubeWidgetConfig()
                // The host draws, and the edit screen starts scaling from, the floored scale. The
                // stored value is lower only if an old file had it; the editor never writes lower.
                val scale = YoutubePanelSize.effectiveScale(placement.scale)
                val widget = YoutubePanelWidget(
                    scale,
                    client.window.guiScale,
                    editMode = client.currentScreen() is WidgetEditScreen,
                    hidden = !placement.visible,
                )
                listOf(
                    HudWidgetEntry(
                        placement.copy(scale = scale),
                        widget,
                        YoutubePlacementEditor,
                        cornerCelebration = false,
                        interactive = YoutubeEditRegion,
                    ),
                )
            }
        }
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            if (editRequest.consume()) client.showScreen(WidgetEditScreen())
        }
    }

    /**
     * Open the HUD edit screen on the next client tick. `/dyetracker youtube edit` can't open it
     * itself: the chat screen that ran the command closes itself right after, closing the edit
     * screen with it.
     */
    fun requestEditScreen() {
        editRequest.request()
    }
}
