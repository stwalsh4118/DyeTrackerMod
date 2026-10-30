package com.dyetracker.youtube

import com.dyetracker.DyeTrackerMod
import com.dyetracker.client.DyeTrackerKeys
import com.dyetracker.client.currentScreen
import com.dyetracker.client.keyboardInputType
import com.dyetracker.config.ConfigManager
import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * The YouTube keybinds (PBI 83): play/pause, back or forward [YoutubeConstants.SEEK_STEP_SECONDS],
 * and open the control screen. Unbound by default, so they never clash with another key; players
 * bind them in Controls → DyeTracker. Vanilla counts key presses only while no screen is open, so
 * they act in game; the control screen and edit mode keep YouTube's own controls. A play/pause or
 * seek press that works sends no chat line; with YouTube off every key sends the off line. The
 * open key goes through [YoutubeActions.openControlScreen], so a missing Chromium is downloaded
 * only after its dialog, and that dialog's answer goes to chat.
 */
object YoutubeKeys {

    private const val PLAY_PAUSE_KEY = "key.dyetracker.youtube_play_pause"
    private const val SEEK_BACK_KEY = "key.dyetracker.youtube_seek_back"
    private const val SEEK_FORWARD_KEY = "key.dyetracker.youtube_seek_forward"
    private const val OPEN_PLAYER_KEY = "key.dyetracker.open_youtube"

    /** Feedback for a press that worked: none, the video itself shows the result. */
    private val NO_FEEDBACK: (Component) -> Unit = {}

    /** Register the four keybinds and the tick listener that acts on their presses. Call once at client init. */
    fun register() {
        val playPause = registerUnbound(PLAY_PAUSE_KEY)
        val seekBack = registerUnbound(SEEK_BACK_KEY)
        val seekForward = registerUnbound(SEEK_FORWARD_KEY)
        val openPlayer = registerUnbound(OPEN_PLAYER_KEY)

        val step = YoutubeConstants.SEEK_STEP_SECONDS
        // Drain every press-counter each tick so each press acts exactly once.
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            while (playPause.consumeClick()) press(client) { YoutubeActions.togglePause(it) }
            while (seekBack.consumeClick()) press(client) { YoutubeActions.seek(-step, it) }
            while (seekForward.consumeClick()) press(client) { YoutubeActions.seek(step, it) }
            while (openPlayer.consumeClick()) {
                if (client.currentScreen() == null) {
                    YoutubeActions.openControlScreen { client.player?.sendSystemMessage(it) }
                }
            }
        }
        DyeTrackerMod.info("YouTube keybinds registered (unbound by default)")
    }

    private fun registerUnbound(translationKey: String): KeyMapping {
        val key = KeyMapping(
            translationKey,
            keyboardInputType(),
            InputConstants.UNKNOWN.value,
            DyeTrackerKeys.CATEGORY,
        )
        KeyMappingHelper.registerKeyMapping(key)
        return key
    }

    /** Run [action] with no feedback when YouTube is on; else send the off line to the player. */
    private fun press(client: Minecraft, action: ((Component) -> Unit) -> Unit) {
        if (!ConfigManager.isYoutubeEnabled()) {
            client.player?.sendSystemMessage(youtubeOffLine())
            return
        }
        action(NO_FEEDBACK)
    }
}
