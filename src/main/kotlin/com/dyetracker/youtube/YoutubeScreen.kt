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
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Util
import kotlin.math.floor

/** The GUI pixels under the player taken by the link field and the gap above it. */
private const val LINK_FIELD_SPACE = YoutubeConstants.LINK_FIELD_GAP + YoutubeConstants.LINK_FIELD_HEIGHT

/**
 * The control screen's player rect in GUI pixels for a [screenWidth] x [screenHeight] screen:
 * [YoutubeConstants.SCREEN_WIDTH_FRACTION] of the width (floored) at 16:9, shrunk when too tall so
 * the player, the gap and the link field below it fit [YoutubeConstants.SCREEN_HEIGHT_FRACTION] of
 * the height. Centered horizontally; the player and field together are centered vertically.
 */
internal fun youtubePlayerRect(screenWidth: Int, screenHeight: Int): Rect {
    var width = floor(screenWidth * YoutubeConstants.SCREEN_WIDTH_FRACTION).toInt()
    var height = width * YoutubeConstants.ASPECT_H / YoutubeConstants.ASPECT_W
    val maxHeight = (floor(screenHeight * YoutubeConstants.SCREEN_HEIGHT_FRACTION).toInt() - LINK_FIELD_SPACE)
        .coerceAtLeast(0)
    if (height > maxHeight) {
        height = maxHeight
        width = height * YoutubeConstants.ASPECT_W / YoutubeConstants.ASPECT_H
    }
    val top = ((screenHeight - height - LINK_FIELD_SPACE) / 2).coerceAtLeast(0)
    return Rect((screenWidth - width) / 2, top, width, height)
}

/** The link field's rect: [YoutubeConstants.LINK_FIELD_GAP] below [player], as wide as it. */
internal fun youtubeLinkFieldRect(player: Rect): Rect =
    Rect(player.x, player.bottom + YoutubeConstants.LINK_FIELD_GAP, player.width, YoutubeConstants.LINK_FIELD_HEIGHT)

/** A GUI-pixel mouse coordinate [mouse] as a browser pixel from the player's [origin] at [guiScale]. */
internal fun toBrowserPx(mouse: Double, origin: Int, guiScale: Int): Int = ((mouse - origin) * guiScale).toInt()

/**
 * The YouTube control screen (PBI 83): the browser drawn centered over the vanilla background, with
 * mouse and keys forwarded to it so YouTube's own controls work, and a link field below it that
 * plays a pasted link on Enter. While the field is focused, keys and characters go to it instead of
 * the browser; a click on the player takes its focus away. Esc goes back to [parent]; the browser
 * keeps playing (the screen never closes it). Nothing is drawn over the video.
 */
class YoutubeScreen(private val parent: Screen?) : Screen(Component.literal(TITLE)) {

    /** The player rect in GUI pixels, as of the last [init]. */
    private var player = Rect(0, 0, 0, 0)

    /** True while a mouse press inside the player is held, so its release reaches the browser too. */
    private var pressInsidePlayer = false

    /** The link field below the player, rebuilt by each [init]. */
    private var linkField: EditBox? = null

    /** Why the last link from the field didn't play, shown under it until [Status.untilMs]. */
    private var status: Status? = null

    /**
     * True once the browser has been given focus with a frame to show. On a first run the browser
     * only appears after [init], whose focus call then had no browser to reach.
     */
    private var browserFocused = false

    override fun init() {
        super.init()
        player = youtubePlayerRect(width, height)
        addLinkField()
        val guiScale = guiScale()
        YoutubeBrowser.resize(player.width * guiScale, player.height * guiScale)
        YoutubeBrowser.setFocus(true)
    }

    // Keys go to the browser until the link field is clicked: vanilla would focus the field after a keyboard input.
    override fun setInitialFocus() {}

    override fun removed() {
        YoutubeBrowser.setFocus(false)
        super.removed()
    }

    override fun onClose() {
        Minecraft.getInstance().showScreen(parent)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        drawStatus(context)
        if (!YoutubeBrowser.isReady()) {
            UiDraw.drawText(
                context,
                font,
                YoutubeSetupState.label(YoutubeBrowser.setupView()),
                0,
                (height - font.lineHeight) / 2,
                UiTheme.Colors.TEXT_PRIMARY,
                availableWidth = width,
                alignment = HorizontalAlignment.CENTER,
            )
            return
        }
        val view = YoutubeBrowser.textureView()
        if (view != null) {
            if (!browserFocused) {
                YoutubeBrowser.setFocus(true)
                browserFocused = true
            }
            context.blitBrowser(view, player.x, player.y, player.right, player.bottom)
        }
        context.requestCursor(YoutubeBrowser.cursorType())
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (!player.contains(click.x(), click.y())) return super.mouseClicked(click, doubled)
        // Keys go back to the browser.
        setFocused(null)
        YoutubeBrowser.setFocus(true)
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
        if (linkFieldFocused()) {
            if (isEnter(event.key())) {
                playFieldLink()
                return true
            }
            return super.keyPressed(event)
        }
        YoutubeBrowser.forwardKeyPressed(event)
        return true
    }

    override fun keyReleased(event: KeyEvent): Boolean {
        if (event.key() == InputConstants.KEY_ESCAPE || linkFieldFocused()) return super.keyReleased(event)
        YoutubeBrowser.forwardKeyReleased(event)
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (linkFieldFocused()) return super.charTyped(event)
        YoutubeBrowser.forwardCharTyped(event)
        return true
    }

    /** Adds the link field at [youtubeLinkFieldRect], keeping the text typed before a resize. */
    private fun addLinkField() {
        val rect = youtubeLinkFieldRect(player)
        val field = EditBox(font, rect.x, rect.y, rect.width, rect.height, Component.literal(LINK_FIELD_LABEL))
        field.setMaxLength(YoutubeConstants.LINK_FIELD_MAX_LENGTH)
        field.setHint(Component.literal(LINK_FIELD_HINT))
        linkField?.let { field.value = it.value }
        linkField = addRenderableWidget(field)
    }

    private fun linkFieldFocused(): Boolean = linkField?.isFocused == true

    /** Plays the field's link: clears the field when it plays, else shows why under it. */
    private fun playFieldLink() {
        val field = linkField ?: return
        var message: Component? = null
        if (YoutubeActions.playLink(field.value) { message = it }) {
            field.value = ""
            status = null
        } else {
            status = message?.let { Status(it.string, Util.getMillis() + STATUS_MS) }
        }
    }

    /** Draws [status] in red under the link field until it expires. */
    private fun drawStatus(context: GuiGraphicsExtractor) {
        val current = status ?: return
        if (Util.getMillis() >= current.untilMs) {
            status = null
            return
        }
        val field = youtubeLinkFieldRect(player)
        UiDraw.drawText(
            context,
            font,
            current.text,
            field.x,
            field.bottom + YoutubeConstants.LINK_FIELD_GAP,
            UiTheme.Colors.STATUS_ERROR,
            availableWidth = field.width,
            alignment = HorizontalAlignment.CENTER,
        )
    }

    private fun isEnter(key: Int): Boolean = key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER

    private fun guiScale(): Int = Minecraft.getInstance().window.guiScale

    private fun browserX(mouseX: Double): Int = toBrowserPx(mouseX, player.x, guiScale())

    private fun browserY(mouseY: Double): Int = toBrowserPx(mouseY, player.y, guiScale())

    /** A status [text] shown under the link field until [untilMs] ([Util.getMillis] time). */
    private data class Status(val text: String, val untilMs: Long)

    private companion object {
        const val TITLE = "YouTube"
        const val LINK_FIELD_LABEL = "YouTube link"
        const val LINK_FIELD_HINT = "Paste a YouTube link and press Enter"
        const val STATUS_MS = 3_000L
    }
}
