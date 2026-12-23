package com.dyetracker.rotation

import com.dyetracker.data.DyeRotation
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.texture.ImageTextureManager
import com.dyetracker.ui.theme.DyeThemeColors
import com.dyetracker.ui.theme.UiTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val TITLE = "Vincent's new rotation"
private const val SKIP_HINT = "Click to skip"
private const val CLOSE_HINT = "Click to continue"

private const val COVER_RGB = 0x0B0B10
private const val WHITE_RGB = 0xFFFFFF
private const val ALPHA_SHIFT = 24
private const val ALPHA_MAX = 0xFF

private const val MARKER_ARGB = 0xFF_FF_D7_00.toInt()
private const val MARKER_WIDTH = 2
private const val RARITY_BAR_HEIGHT = 3
private const val TILE_GAP = 3
private const val SPRITE_INSET = 5

/** The strips darken toward both ends in this many steps, each this wide, down to this alpha. */
private const val EDGE_STEPS = 10
private const val EDGE_STEP_WIDTH = 5
private const val EDGE_ALPHA = 0.85f

/** How long a stopped reel flashes white, and how strongly at first. */
private const val FLASH_MS = 400L
private const val FLASH_ALPHA = 0.7f

private const val MAX_STRIP_WIDTH = 360
private const val SIDE_MARGIN = 16
private const val HEADER_HEIGHT = 30
private const val HINT_HEIGHT = 16

/** Under each strip: the room for its dye's name, and the name's distance from the strip. */
private const val NAME_HEIGHT = 16
private const val NAME_GAP = 3
private val STRIP_HEIGHTS = 20..64

/** Clicks this soon after the reveal starts are the ones that opened the menu. */
private const val CLICK_GRACE_MS = 400L

private const val TICK_VOLUME = 0.25f
private const val STOP_VOLUME = 0.6f

/** The height of each of [count] strips on a screen [screenHeight] tall. */
internal fun stripHeight(count: Int, screenHeight: Int): Int =
    ((screenHeight - HEADER_HEIGHT - HINT_HEIGHT) / count - NAME_HEIGHT).coerceIn(STRIP_HEIGHTS)

/** [rgb] with [alpha] from 0 to 1. */
private fun argb(rgb: Int, alpha: Float): Int =
    ((alpha.coerceIn(0f, 1f) * ALPHA_MAX).roundToInt() shl ALPHA_SHIFT) or (rgb and WHITE_RGB)

/** Cover the whole [width]×[height] screen, [cover] of 1 hiding what is under it. */
internal fun drawRevealCover(context: GuiGraphicsExtractor, width: Int, height: Int, cover: Float = 1f) {
    UiDraw.fillRect(context, 0, 0, width, height, argb(COVER_RGB, cover))
}

/**
 * One running reveal of [rotation] (PBI 95), from [startMs]: draws the case-opening reels over the
 * whole screen, plays their sounds and takes clicks. Client thread only.
 */
class RevealView private constructor(
    private val rotation: DyeRotation,
    private val timeline: RevealTimeline,
    private val startMs: Long,
) {
    /** What clicks have skipped so far. */
    private var skippedMs = 0L
    private var lastElapsedMs = 0L

    private fun elapsed(nowMs: Long): Long = nowMs - startMs + skippedMs

    fun isOver(nowMs: Long): Boolean = elapsed(nowMs) >= timeline.endMs

    /** A click: on to the result, then close. */
    fun advance(nowMs: Long) {
        val elapsed = elapsed(nowMs)
        if (elapsed >= CLICK_GRACE_MS) skippedMs += timeline.skipFrom(elapsed) - elapsed
    }

    fun draw(context: GuiGraphicsExtractor, width: Int, height: Int, nowMs: Long) {
        val elapsed = elapsed(nowMs)
        playSounds(lastElapsedMs, elapsed)
        lastElapsedMs = elapsed

        drawRevealCover(context, width, height, timeline.cover(elapsed))
        if (elapsed >= timeline.fadeMs) return

        val font = Minecraft.getInstance().font
        val heading = rotation.skyblockYear?.let { "$TITLE · Year $it" } ?: TITLE
        centered(context, heading, width, SIDE_MARGIN, UiTheme.Colors.TEXT_PRIMARY)

        val stripHeight = stripHeight(timeline.reels.size, height)
        val stripWidth = (width - 2 * SIDE_MARGIN).coerceAtMost(MAX_STRIP_WIDTH)
        val rowHeight = stripHeight + NAME_HEIGHT
        val left = (width - stripWidth) / 2
        val free = height - HEADER_HEIGHT - HINT_HEIGHT - rowHeight * timeline.reels.size
        val top = HEADER_HEIGHT + (free / 2).coerceAtLeast(0)
        timeline.reels.forEachIndexed { index, reel ->
            val y = top + index * rowHeight
            drawStrip(context, reel, left, y, stripWidth, stripHeight, elapsed)
            if (reel.stopped(elapsed)) {
                val boost = if (reel.prize.boost > 1) " · ${reel.prize.boost}x" else ""
                centered(
                    context, DyeCatalog.displayNameOr(reel.prize.dyeId) + boost, width, y + stripHeight + NAME_GAP,
                    boostColor(reel.prize.boost),
                )
            }
        }
        val hint = if (elapsed < timeline.resultMs) SKIP_HINT else CLOSE_HINT
        centered(context, hint, width, height - font.lineHeight - NAME_GAP, UiTheme.Colors.TEXT_SUBTLE)
    }

    private fun drawStrip(
        context: GuiGraphicsExtractor, reel: RevealReel, left: Int, y: Int, width: Int, height: Int, elapsed: Long,
    ) {
        val stopped = reel.stopped(elapsed)
        val position = reel.position(elapsed)
        val centre = left + width / 2f
        val reach = width / 2f / height + 1

        UiDraw.fillRect(context, left, y, width, height, UiTheme.Colors.CARD_BACKGROUND)
        context.enableScissor(left, y, left + width, y + height)
        val pose = context.pose()
        val visible = floor(position - reach).toInt()..ceil(position + reach).toInt()
        for (i in visible) {
            val dyeId = reel.tiles.getOrNull(i) ?: continue
            // Moved by the matrix, not by whole pixels, so a reel that has almost stopped still glides.
            pose.pushMatrix()
            pose.translate(centre + (i - position) * height - height / 2f, y.toFloat())
            drawTile(context, dyeId, height, dimmed = stopped && i != reel.winner)
            pose.popMatrix()
        }
        drawEdges(context, left, y, width, height)
        if (stopped) {
            val flash = FLASH_ALPHA * (1f - (elapsed - reel.stopMs).toFloat() / FLASH_MS)
            if (flash > 0f) UiDraw.fillRect(context, left, y, width, height, argb(WHITE_RGB, flash))
        }
        context.disableScissor()

        if (stopped) {
            UiDraw.strokeRect(
                context, centre.roundToInt() - height / 2, y, height, height, boostColor(reel.prize.boost), MARKER_WIDTH,
            )
        } else {
            UiDraw.fillRect(context, centre.roundToInt() - MARKER_WIDTH / 2, y - 2, MARKER_WIDTH, height + 4, MARKER_ARGB)
        }
        UiDraw.strokeRect(context, left - 1, y - 1, width + 2, height + 2, UiTheme.Colors.CARD_BORDER)
    }

    /** One [size]×[size] tile at the origin: the dye's art over a bar in its color, like a case item's rarity. */
    private fun drawTile(context: GuiGraphicsExtractor, dyeId: String, size: Int, dimmed: Boolean) {
        val inner = size - TILE_GAP
        UiDraw.fillRect(context, TILE_GAP / 2, 0, inner, size, UiTheme.Colors.ICON_BOX_TINT)
        val color = DyeThemeColors.COLORS[dyeId] ?: WHITE_RGB
        UiDraw.fillRect(context, TILE_GAP / 2, size - RARITY_BAR_HEIGHT, inner, RARITY_BAR_HEIGHT, argb(color, 1f))

        val imageId = DyeSprites.spriteId(dyeId)
        val art = size - RARITY_BAR_HEIGHT - 2 * SPRITE_INSET
        ImageTextureManager.currentFrameIdentifier(imageId, 0L, false)?.let { texture ->
            UiDraw.blitStretched(
                context, texture, (size - art) / 2, SPRITE_INSET, art, art,
                ImageTextureManager.widthOf(imageId), ImageTextureManager.heightOf(imageId),
            )
        }
        if (dimmed) UiDraw.fillRect(context, 0, 0, size, size, UiTheme.Colors.HIDDEN_DIM)
    }

    private fun drawEdges(context: GuiGraphicsExtractor, left: Int, y: Int, width: Int, height: Int) {
        for (step in 0 until EDGE_STEPS) {
            val shade = argb(COVER_RGB, EDGE_ALPHA * (EDGE_STEPS - step) / EDGE_STEPS)
            val inset = step * EDGE_STEP_WIDTH
            UiDraw.fillRect(context, left + inset, y, EDGE_STEP_WIDTH, height, shade)
            UiDraw.fillRect(context, left + width - inset - EDGE_STEP_WIDTH, y, EDGE_STEP_WIDTH, height, shade)
        }
    }

    private fun centered(context: GuiGraphicsExtractor, text: String, width: Int, y: Int, argb: Int) {
        UiDraw.drawText(
            context, Minecraft.getInstance().font, text, 0, y, argb,
            availableWidth = width, alignment = HorizontalAlignment.CENTER,
        )
    }

    private fun playSounds(fromMs: Long, toMs: Long) {
        val stopped = timeline.stoppedBetween(fromMs, toMs)
        when {
            stopped == null -> if (timeline.ticked(fromMs, toMs)) play(SoundEvents.NOTE_BLOCK_HAT.value(), 1f, TICK_VOLUME)
            stopped.prize.boost >= BOOST_3X_MULTIPLIER -> play(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, STOP_VOLUME)
            else -> play(SoundEvents.PLAYER_LEVELUP, 1f, STOP_VOLUME)
        }
    }

    private fun play(sound: SoundEvent, pitch: Float, volume: Float) {
        Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(sound, pitch, volume))
    }

    companion object {
        /** Start revealing [rotation] at [nowMs]; `null` when it has no dyes. */
        fun start(rotation: DyeRotation, nowMs: Long): RevealView? =
            RevealTimeline.of(rotation, DyeThemeColors.COLORS.keys.toList())?.let { RevealView(rotation, it, nowMs) }
    }
}
