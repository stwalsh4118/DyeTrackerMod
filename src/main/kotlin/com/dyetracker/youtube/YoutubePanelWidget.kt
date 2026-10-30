package com.dyetracker.youtube

import com.dyetracker.client.blitBrowser
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.RenderContext
import com.dyetracker.ui.core.Size
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.core.Widget
import com.dyetracker.ui.theme.UiTheme
import net.minecraft.client.Minecraft

/**
 * The YouTube HUD panel (PBI 83): the browser's frame inside a [YoutubePanelSize.BORDER_GUI_PX]
 * themed border, sized so the video is [YoutubePanelSize.BASE_WIDTH_PX] x
 * [YoutubePanelSize.BASE_HEIGHT_PX] real pixels at placement scale 1. The border goes around the
 * video, never on it; nothing is drawn over the video. Before Chromium is ready it shows a
 * "Starting…" placeholder instead.
 *
 * [scale] is the placement scale the host draws it at (already floored by
 * [YoutubePanelSize.effectiveScale]) and [guiScale] the window's GUI scale: each draw sizes the
 * browser to the real pixels the video covers, so it renders sharp at any scale.
 *
 * In the HUD edit screen ([editMode]) a [YoutubePanelSize.grabBarHeight] bar sits on top of the
 * frame to drag the panel by, and the edit screen's label lands on it; the video is below it, never
 * under it. A [hidden] panel (only drawn in edit mode) shows a plain "YouTube" placeholder instead of
 * the video, so the edit screen's dim and strike never cover the player.
 */
class YoutubePanelWidget(
    private val scale: Float,
    private val guiScale: Int,
    private val editMode: Boolean = false,
    private val hidden: Boolean = false,
) : Widget {

    private val videoGui = YoutubePanelSize.videoGuiSize(guiScale)

    private val font get() = Minecraft.getInstance().font

    override fun measure(): Size = YoutubePanelSize.panelGuiSize(guiScale, scale, grabBar = editMode)

    override fun draw(ctx: RenderContext, x: Int, y: Int) {
        val size = measure()
        val context = ctx.drawContext
        val video = YoutubePanelSize.videoArea(guiScale, scale, grabBar = editMode)
        // The frame starts below the grab bar (if any) and goes around the video.
        val frameTop = video.y - YoutubePanelSize.BORDER_GUI_PX
        if (editMode) UiDraw.fillRect(context, x, y, size.width, frameTop, UiTheme.Colors.PANEL_BORDER)
        UiDraw.strokeRect(
            context,
            x,
            y + frameTop,
            size.width,
            size.height - frameTop,
            UiTheme.Colors.PANEL_BORDER,
            YoutubePanelSize.BORDER_GUI_PX,
        )
        val videoX = x + video.x
        val videoY = y + video.y
        val pixels = YoutubePanelSize.browserPixels(videoGui, scale, guiScale)
        YoutubeBrowser.resize(pixels.width, pixels.height)
        if (hidden) {
            drawPlaceholder(ctx, videoX, videoY, subtitle = null)
            return
        }
        val view = if (YoutubeBrowser.isReady()) YoutubeBrowser.textureView() else null
        if (view == null) {
            drawPlaceholder(ctx, videoX, videoY, STARTING_TEXT)
            return
        }
        context.blitBrowser(view, videoX, videoY, videoX + videoGui.width, videoY + videoGui.height)
    }

    /**
     * A placeholder in the video area: a themed fill with "YouTube", over [subtitle] when there is
     * one ("Starting…" before Chromium is ready), centered.
     */
    private fun drawPlaceholder(ctx: RenderContext, videoX: Int, videoY: Int, subtitle: String?) {
        val context = ctx.drawContext
        UiDraw.fillRect(context, videoX, videoY, videoGui.width, videoGui.height, UiTheme.Colors.PANEL_BACKGROUND)
        val textHeight = if (subtitle == null) font.lineHeight else font.lineHeight * 2 + UiTheme.Spacing.INNER_GAP
        val titleY = videoY + (videoGui.height - textHeight) / 2
        UiDraw.drawText(
            context,
            font,
            TITLE,
            videoX,
            titleY,
            UiTheme.Colors.TEXT_PRIMARY,
            availableWidth = videoGui.width,
            alignment = HorizontalAlignment.CENTER,
        )
        if (subtitle == null) return
        UiDraw.drawText(
            context,
            font,
            subtitle,
            videoX,
            titleY + font.lineHeight + UiTheme.Spacing.INNER_GAP,
            UiTheme.Colors.TEXT_SECONDARY,
            availableWidth = videoGui.width,
            alignment = HorizontalAlignment.CENTER,
        )
    }

    private companion object {
        const val TITLE = "YouTube"
        const val STARTING_TEXT = "Starting…"
    }
}
