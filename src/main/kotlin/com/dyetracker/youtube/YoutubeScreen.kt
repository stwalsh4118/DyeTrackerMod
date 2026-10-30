package com.dyetracker.youtube

import com.dyetracker.client.blitBrowser
import com.dyetracker.client.showScreen
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.theme.UiTheme
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.floor

/**
 * The control screen's player rect in GUI pixels for a [screenWidth] x [screenHeight] screen:
 * [YoutubeConstants.SCREEN_WIDTH_FRACTION] of the width (floored) at 16:9, shrunk to fit
 * [YoutubeConstants.SCREEN_HEIGHT_FRACTION] of the height when too tall, centered.
 */
internal fun youtubePlayerRect(screenWidth: Int, screenHeight: Int): Rect {
    var width = floor(screenWidth * YoutubeConstants.SCREEN_WIDTH_FRACTION).toInt()
    var height = width * YoutubeConstants.ASPECT_H / YoutubeConstants.ASPECT_W
    val maxHeight = floor(screenHeight * YoutubeConstants.SCREEN_HEIGHT_FRACTION).toInt()
    if (height > maxHeight) {
        height = maxHeight
        width = height * YoutubeConstants.ASPECT_W / YoutubeConstants.ASPECT_H
    }
    return Rect((screenWidth - width) / 2, (screenHeight - height) / 2, width, height)
}

/** A GUI-pixel mouse coordinate [mouse] as a browser pixel from the player's [origin] at [guiScale]. */
internal fun toBrowserPx(mouse: Double, origin: Int, guiScale: Int): Int = ((mouse - origin) * guiScale).toInt()

/**
 * The YouTube control screen (PBI 83): the browser drawn centered over the vanilla background, with
 * mouse and keys forwarded to it so YouTube's own controls work. Esc goes back to [parent]; the
 * browser keeps playing (the screen never closes it). Nothing is drawn over the video.
 */
class YoutubeScreen(private val parent: Screen?) : Screen(Component.literal(TITLE)) {

    /** The player rect in GUI pixels, as of the last [init]. */
    private var player = Rect(0, 0, 0, 0)

    /** True while a mouse press inside the player is held, so its release reaches the browser too. */
    private var pressInsidePlayer = false

    override fun init() {
        super.init()
        player = youtubePlayerRect(width, height)
        val guiScale = guiScale()
        YoutubeBrowser.resize(player.width * guiScale, player.height * guiScale)
        YoutubeBrowser.setFocus(true)
    }

    override fun removed() {
        YoutubeBrowser.setFocus(false)
        super.removed()
    }

    override fun onClose() {
        Minecraft.getInstance().showScreen(parent)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        if (!YoutubeBrowser.isReady()) {
            UiDraw.drawText(
                context,
                font,
                NOT_READY_TEXT,
                0,
                (height - font.lineHeight) / 2,
                UiTheme.Colors.TEXT_PRIMARY,
                availableWidth = width,
                alignment = HorizontalAlignment.CENTER,
            )
            return
        }
        val view = YoutubeBrowser.textureView()
        if (view != null) context.blitBrowser(view, player.x, player.y, player.right, player.bottom)
        context.requestCursor(YoutubeBrowser.cursorType())
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (!player.contains(click.x(), click.y())) return super.mouseClicked(click, doubled)
        pressInsidePlayer = true
        YoutubeBrowser.forwardMouseClicked(browserX(click.x()), browserY(click.y()), click, doubled)
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        if (!pressInsidePlayer && !player.contains(click.x(), click.y())) return super.mouseReleased(click)
        pressInsidePlayer = false
        YoutubeBrowser.forwardMouseReleased(browserX(click.x()), browserY(click.y()), click)
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (!player.contains(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        YoutubeBrowser.forwardMouseScrolled(browserX(mouseX), browserY(mouseY), verticalAmount)
        return true
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        // Every move goes to the browser, inside the player or not: MCEF's onMouseMoved sends the
        // page its mouse-enter and mouse-leave from whether the point is inside the browser.
        YoutubeBrowser.forwardMouseMoved(browserX(mouseX), browserY(mouseY))
        super.mouseMoved(mouseX, mouseY)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.key() == InputConstants.KEY_ESCAPE) return super.keyPressed(event)
        YoutubeBrowser.forwardKeyPressed(event)
        return true
    }

    override fun keyReleased(event: KeyEvent): Boolean {
        if (event.key() == InputConstants.KEY_ESCAPE) return super.keyReleased(event)
        YoutubeBrowser.forwardKeyReleased(event)
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        YoutubeBrowser.forwardCharTyped(event)
        return true
    }

    private fun guiScale(): Int = Minecraft.getInstance().window.guiScale

    private fun browserX(mouseX: Double): Int = toBrowserPx(mouseX, player.x, guiScale())

    private fun browserY(mouseY: Double): Int = toBrowserPx(mouseY, player.y, guiScale())

    private companion object {
        const val TITLE = "YouTube"
        const val NOT_READY_TEXT = "YouTube is not ready. Run /dyetracker youtube on."
    }
}
