package com.dyetracker.youtube

import com.dyetracker.config.ConfigManager
import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.hud.HeldButtons
import com.dyetracker.ui.hud.InteractiveRegion
import net.minecraft.client.Minecraft
import net.minecraft.client.input.MouseButtonEvent

/**
 * The YouTube panel's video in the HUD edit screen (PBI 83, task 83-10): mouse moves, presses and
 * releases there go to the browser, so YouTube's own controls (play, seek bar, settings) work while
 * the panel is being placed. The edit screen keeps the keys. The browser has focus while any button
 * pressed here is held, and loses it on the last one's release (which the edit screen also sends
 * when it closes mid-press).
 *
 * The area is the video below the grab bar, as [YoutubePanelWidget] lays it out in edit mode, and is
 * empty while Chromium isn't ready or the panel is hidden (it then shows a placeholder), so a click
 * there drags the panel as usual.
 */
object YoutubeEditRegion : InteractiveRegion {

    private val NO_AREA = Rect(0, 0, 0, 0)

    /** The buttons pressed here and not yet released. */
    private val held = HeldButtons<Unit>()

    override fun area(): Rect {
        if (!YoutubeBrowser.isReady() || !placement().visible) return NO_AREA
        return YoutubePanelSize.videoArea(guiScale(), placement().scale, grabBar = true)
    }

    override fun mouseMoved(localX: Double, localY: Double) {
        val (x, y) = browserPx(localX, localY)
        YoutubeBrowser.forwardMouseMoved(x, y)
    }

    override fun mouseClicked(localX: Double, localY: Double, click: MouseButtonEvent, doubled: Boolean) {
        val (x, y) = browserPx(localX, localY)
        if (held.press(click.button(), Unit)) YoutubeBrowser.setFocus(true)
        YoutubeBrowser.forwardMouseClicked(x, y, click, doubled)
    }

    override fun mouseReleased(localX: Double, localY: Double, click: MouseButtonEvent) {
        val (x, y) = browserPx(localX, localY)
        YoutubeBrowser.forwardMouseReleased(x, y, click)
        if (held.release(click.button()) && held.isEmpty()) YoutubeBrowser.setFocus(false)
    }

    /** A panel-local point as a browser pixel: from the video's top-left, times the scale and GUI scale. */
    private fun browserPx(localX: Double, localY: Double): Pair<Int, Int> {
        val guiScale = guiScale()
        val scale = placement().scale
        val video = YoutubePanelSize.videoArea(guiScale, scale, grabBar = true)
        return YoutubePanelSize.localToBrowserPx(localX - video.x, localY - video.y, scale, guiScale)
    }

    private fun placement(): YoutubeWidgetConfig =
        ConfigManager.youtubePlacements.all().firstOrNull() ?: YoutubeWidgetConfig()

    private fun guiScale(): Int = Minecraft.getInstance().window.guiScale
}
