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
 */
class YoutubePanelWidget(private val scale: Float, private val guiScale: Int) : Widget {

    private val videoGui = YoutubePanelSize.videoGuiSize(guiScale)

    private val font get() = Minecraft.getInstance().font

    override fun measure(): Size = Size(videoGui.width + BORDERS, videoGui.height + BORDERS)

    override fun draw(ctx: RenderContext, x: Int, y: Int) {
        val size = measure()
        val context = ctx.drawContext
        UiDraw.strokeRect(context, x, y, size.width, size.height, UiTheme.Colors.PANEL_BORDER, YoutubePanelSize.BORDER_GUI_PX)
        val videoX = x + YoutubePanelSize.BORDER_GUI_PX
        val videoY = y + YoutubePanelSize.BORDER_GUI_PX
        val pixels = YoutubePanelSize.browserPixels(videoGui, scale, guiScale)
        YoutubeBrowser.resize(pixels.width, pixels.height)
        val view = if (YoutubeBrowser.isReady()) YoutubeBrowser.textureView() else null
        if (view == null) {
            drawStarting(ctx, videoX, videoY)
            return
        }
        context.blitBrowser(view, videoX, videoY, videoX + videoGui.width, videoY + videoGui.height)
    }

    /** The not-ready placeholder: a themed fill with "YouTube" over "Starting…", centered in the video area. */
    private fun drawStarting(ctx: RenderContext, videoX: Int, videoY: Int) {
        val context = ctx.drawContext
        UiDraw.fillRect(context, videoX, videoY, videoGui.width, videoGui.height, UiTheme.Colors.PANEL_BACKGROUND)
        val textHeight = font.lineHeight * 2 + UiTheme.Spacing.INNER_GAP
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
        UiDraw.drawText(
            context,
            font,
            STARTING_TEXT,
            videoX,
            titleY + font.lineHeight + UiTheme.Spacing.INNER_GAP,
            UiTheme.Colors.TEXT_SECONDARY,
            availableWidth = videoGui.width,
            alignment = HorizontalAlignment.CENTER,
        )
    }

    private companion object {
        /** The border on both sides of one axis. */
        const val BORDERS = 2 * YoutubePanelSize.BORDER_GUI_PX
        const val TITLE = "YouTube"
        const val STARTING_TEXT = "Starting…"
    }
}
