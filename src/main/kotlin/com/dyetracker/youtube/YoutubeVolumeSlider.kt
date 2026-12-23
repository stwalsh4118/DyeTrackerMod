package com.dyetracker.youtube

import com.dyetracker.config.ConfigManager
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/** The volume slider's text for [percent], such as "50%". */
private fun volumeLabel(percent: Int): String = "$percent%"

/**
 * The Settings tab's YouTube volume slider (PBI 83), a vanilla slider over `0..1` for the player's
 * own volume `0..100` ([YoutubePlayback.percentFromSlider]), labeled "50%". It starts at the saved
 * volume. Moving it changes only its label; releasing the mouse, or the key that moved it, saves
 * the volume ([ConfigManager.setYoutubeVolume]), so holding an arrow key saves once, and the
 * playback ticker sends the saved volume to the page on the next tick.
 */
class YoutubeVolumeSlider(x: Int, y: Int, width: Int, height: Int) : AbstractSliderButton(
    x,
    y,
    width,
    height,
    Component.literal(volumeLabel(ConfigManager.youtubeVolume())),
    YoutubePlayback.sliderFromPercent(ConfigManager.youtubeVolume()),
) {

    /** A key press moved the slider and its release hasn't saved it yet. */
    private var keyMoveUnsaved = false

    override fun updateMessage() {
        message = Component.literal(volumeLabel(YoutubePlayback.percentFromSlider(value)))
    }

    /** Saved on release, not per step, so a drag writes the config once. */
    override fun applyValue() {}

    /** The drag (or click) ended: save the slider's value. */
    override fun onRelease(event: MouseButtonEvent) {
        super.onRelease(event)
        saveVolume()
    }

    /** An arrow key moves the slider a step, once per auto-repeat while held; [keyReleased] saves. */
    override fun keyPressed(event: KeyEvent): Boolean {
        val handled = super.keyPressed(event)
        if (handled) keyMoveUnsaved = true
        return handled
    }

    /** The key that moved the slider was released: save its value, once per key gesture. */
    override fun keyReleased(event: KeyEvent): Boolean {
        if (keyMoveUnsaved) {
            keyMoveUnsaved = false
            saveVolume()
        }
        return super.keyReleased(event)
    }

    /** Save the slider's volume when it differs from the saved one, so nothing is written for nothing. */
    private fun saveVolume() {
        val percent = YoutubePlayback.percentFromSlider(value)
        if (percent != ConfigManager.youtubeVolume()) ConfigManager.setYoutubeVolume(percent)
    }
}
