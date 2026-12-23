package com.dyetracker.rotation

import com.dyetracker.DyeTrackerMod
import com.dyetracker.data.DyeRotation
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.texture.ImageTextureManager
import com.dyetracker.ui.theme.DyeThemeColors
import com.dyetracker.ui.theme.UiTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.resources.Identifier
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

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

/** How much a strip grows as its reel is about to stop, and how far the other strips darken. */
private const val TENSION_ZOOM = 0.05f
private const val TENSION_3X_ZOOM = 0.12f
private const val TENSION_DIM = 0.55f

/** The marker jumps this many pixels as a tile's edge passes, for this part of the tile. */
private const val MARKER_KICK_PX = 5f
private const val MARKER_KICK_TILES = 0.3f

/** The whole screen lights up in the color of a dye that lands. */
private const val TINT_MS = 700L
private const val TINT_ALPHA = 0.22f
private const val TINT_3X_ALPHA = 0.4f

/** The ring that runs out from a landing, and the glow that stays behind the dye. */
private const val RING_MS = 450L
private const val RING_REACH = 1.6f
private const val RING_3X_REACH = 4f
private const val GLOW_STEPS = 6
private const val GLOW_STEP_PX = 2
private const val GLOW_ALPHA = 0.09f

/** The soft starburst that turns behind a landing: a white texture, tinted, fading out toward its edge. */
private val STARBURST: Identifier = Identifier.fromNamespaceAndPath(DyeTrackerMod.MOD_ID, "reveal/starburst.png")
private const val STARBURST_PX = 768

/** One layer of a starburst: its radius as a part of the screen's diagonal, and how fast it turns. */
private class BurstLayer(val radius: Float, val alpha: Float, val turnMs: Float)

/** A 3x dye's starburst fills the screen: two layers turning against each other, and a hot core. */
private val BURST_BOOST_LAYER = BurstLayer(radius = 1.05f, alpha = 0.9f, turnMs = 26_000f)
private val BURST_DYE_LAYER = BurstLayer(radius = 0.85f, alpha = 0.7f, turnMs = -17_000f)
private val BURST_CORE_LAYER = BurstLayer(radius = 0.3f, alpha = 0.6f, turnMs = 9_000f)
private const val BURST_DYE_LIGHTEN = 0.1f
private const val BURST_CORE_LIGHTEN = 0.5f

/** One the player wants adds a third large layer, and jumps with every blow of it. */
private val BURST_JACKPOT_LAYER = BurstLayer(radius = 1.3f, alpha = 0.6f, turnMs = 11_000f)
private const val BURST_JACKPOT_JUMP = 0.3f
private const val BURST_JUMP_MS = 450L

/** Any other dye gets a small one in its own color, for this long; a larger one when the player wants it. */
private val BURST_SMALL_LAYER = BurstLayer(radius = 0.38f, alpha = 0.9f, turnMs = 12_000f)
private const val BURST_SMALL_MS = 1_300L
private val BURST_WANTED_LAYER = BurstLayer(radius = 0.62f, alpha = 0.9f, turnMs = 9_000f)
private const val BURST_WANTED_MS = 2_000L

/** How strong the starbursts are for players who hide lightning flashes. */
private const val BURST_SOFT = 0.35f

/** The dark plate behind text, so it stays readable over a starburst: its room around the text, and its alpha. */
private const val PLATE_PADDING = 3
private const val PLATE_ALPHA = 0.78f

/** A name lands this large. */
private const val NAME_PUNCH_SCALE = 2f
private const val NAME_PUNCH_MS = 300L

private const val CONFETTI_WIDTH = 4
private const val CONFETTI_HEIGHT = 2
private const val CONFETTI_ALPHA = 0.9f

/** Marks the dyes the player wants, on the tiles passing by and on the names. */
private const val WANTED_MARK = "★"
private const val WANTED_MARK_INSET = 4

/** The heading of a 3x dye the player wants, this many times as large when there is room above the strips. */
private const val JACKPOT_TITLE = "$WANTED_MARK JACKPOT $WANTED_MARK"
private const val JACKPOT_SCALE = 3f
private const val JACKPOT_SMALL_SCALE = 2f
private const val JACKPOT_ROOM = 52

/** The 3x dye's strip is lit gold from the start. */
private const val GOLD_STRIP_ALPHA = 0.1f

/** The height of each of [count] strips on a screen [screenHeight] tall. */
internal fun stripHeight(count: Int, screenHeight: Int): Int =
    ((screenHeight - HEADER_HEIGHT - HINT_HEIGHT) / count - NAME_HEIGHT).coerceIn(STRIP_HEIGHTS)

/** [rgb] with [alpha] from 0 to 1. */
private fun argb(rgb: Int, alpha: Float): Int =
    ((alpha.coerceIn(0f, 1f) * ALPHA_MAX).roundToInt() shl ALPHA_SHIFT) or (rgb and WHITE_RGB)

/** [rgb] moved toward white by [amount] from 0 to 1. */
private fun lighten(rgb: Int, amount: Float): Int {
    var mixed = 0
    for (shift in intArrayOf(16, 8, 0)) {
        val channel = rgb shr shift and ALPHA_MAX
        mixed = mixed or ((channel + (ALPHA_MAX - channel) * amount).roundToInt() shl shift)
    }
    return mixed
}

private fun dyeColor(dyeId: String): Int = DyeThemeColors.COLORS[dyeId] ?: WHITE_RGB

/** Cover the whole [width]×[height] screen, [cover] of 1 hiding what is under it. */
internal fun drawRevealCover(context: GuiGraphicsExtractor, width: Int, height: Int, cover: Float = 1f) {
    UiDraw.fillRect(context, 0, 0, width, height, argb(COVER_RGB, cover))
}

/**
 * One running reveal of [rotation] (PBI 95), from [startMs]: draws the case-opening reels over the
 * whole screen, plays its sounds and takes clicks. The player wants the dyes in [wanted]. Client
 * thread only.
 */
class RevealView private constructor(
    private val rotation: DyeRotation,
    private val timeline: RevealTimeline,
    private val wanted: Set<String>,
    private val startMs: Long,
) {
    /** What clicks have skipped so far. */
    private var skippedMs = 0L
    private var lastElapsedMs = 0L

    private val sounds = RevealSounds(timeline)

    /** Per reel, the sparks of each blow of its landing. */
    private val sparks = timeline.reels.map { reel ->
        val force = reel.prize.hit.force
        force.blowsMs.map { sparks(force, Random.Default) }
    }
    private val confetti = timeline.reels.map {
        // One color more than there are dyes: gold.
        confetti(it.prize.hit.force.confetti, timeline.reels.size + 1, Random.Default)
    }

    private fun elapsed(nowMs: Long): Long = nowMs - startMs + skippedMs

    fun isOver(nowMs: Long): Boolean = elapsed(nowMs) >= timeline.endMs

    /** A click: on to the result, then close. */
    fun advance(nowMs: Long) {
        val elapsed = elapsed(nowMs)
        if (elapsed >= CLICK_GRACE_MS) skippedMs += timeline.skipFrom(elapsed) - elapsed
    }

    /** The screen under the reveal closed: stop its sounds. */
    fun silence() = sounds.stop()

    fun draw(context: GuiGraphicsExtractor, width: Int, height: Int, nowMs: Long) {
        val elapsed = elapsed(nowMs)
        sounds.play(lastElapsedMs, elapsed)
        lastElapsedMs = elapsed

        drawRevealCover(context, width, height, timeline.cover(elapsed))
        val darkness = timeline.darkness(elapsed)
        if (darkness >= 1f) return

        // The game's own accessibility settings: no flashes and a softer starburst, and less or no shaking.
        val options = Minecraft.getInstance().options
        val flashes = !options.hideLightningFlash().get()
        val (shakeX, shakeY) = shake(timeline.reels, elapsed)
        val shakeScale = options.screenEffectScale().get().toFloat()

        if (flashes) drawTint(context, width, height, elapsed)
        val pose = context.pose()
        pose.pushMatrix()
        pose.translate(shakeX * shakeScale, shakeY * shakeScale)
        drawReels(context, width, height, elapsed, flashes)
        pose.popMatrix()
        if (darkness > 0f) {
            context.nextStratum()
            drawRevealCover(context, width, height, darkness)
        }
    }

    private fun drawReels(context: GuiGraphicsExtractor, width: Int, height: Int, elapsed: Long, flashes: Boolean) {
        val font = Minecraft.getInstance().font
        val count = timeline.reels.size
        val stripHeight = stripHeight(count, height)
        val stripWidth = (width - 2 * SIDE_MARGIN).coerceAtMost(MAX_STRIP_WIDTH)
        val rowHeight = stripHeight + NAME_HEIGHT
        val free = height - HEADER_HEIGHT - HINT_HEIGHT - rowHeight * count
        val top = HEADER_HEIGHT + (free / 2).coerceAtLeast(0)
        val centreX = width / 2f
        val rowTop = { index: Int -> top + timeline.row(index) * rowHeight }
        val centreY = { index: Int -> rowTop(index) + stripHeight / 2f }

        // The strip about to stop is drawn last, over its neighbours as it grows.
        val tensions = timeline.reels.map { tension(it, elapsed) }
        for (index in timeline.reels.indices.sortedBy { tensions[it] }) {
            val reel = timeline.reels[index]
            val dim = TENSION_DIM * (tensions.filterIndexed { other, _ -> other != index }.maxOrNull() ?: 0f)
            val zoom = 1f + tensions[index] * if (reel.is3x) TENSION_3X_ZOOM else TENSION_ZOOM
            val side = if (timeline.row(index) % 2 == 0) -1 else 1
            at(context, centreX + side * introOffset(timeline.row(index), elapsed) * width, centreY(index), zoom) {
                drawStrip(context, reel, stripWidth, stripHeight, elapsed, dim, flashes)
            }
        }

        // Over every strip: the starbursts, then the dyes that landed. First all glows, then all dyes, then all names, so
        // none covers its neighbour's.
        context.nextStratum()
        val landed = timeline.reels.withIndex().filter { (_, reel) -> reel.stopped(elapsed) }
        val diagonal = hypot(width.toFloat(), height.toFloat())
        for ((index, reel) in landed) {
            drawStarburst(
                context, reel, centreX, centreY(index), diagonal, elapsed - reel.stopMs, if (flashes) 1f else BURST_SOFT,
            )
        }
        val jackpot = landed.firstOrNull { it.value.prize.hit == RevealHit.JACKPOT }?.value
        if (jackpot != null) {
            val large = if (top >= JACKPOT_ROOM) JACKPOT_SCALE else JACKPOT_SMALL_SCALE
            val slam = impact(RevealHit.JACKPOT.sinceBlow(elapsed - jackpot.stopMs), NAME_PUNCH_MS).pow(2)
            at(context, centreX, top / 2f, large * (1f + (NAME_PUNCH_SCALE - 1f) * slam)) {
                onPlate(context, JACKPOT_TITLE, 0, -font.lineHeight / 2, boostColor(BOOST_3X_MULTIPLIER))
            }
        } else {
            val heading = rotation.skyblockYear?.let { "$TITLE · Year $it" } ?: TITLE
            onPlate(context, heading, width, SIDE_MARGIN, UiTheme.Colors.TEXT_PRIMARY)
        }

        // A reel may still be sliding its last bit onto the winner.
        val winnerX = { reel: RevealReel -> centreX + (reel.winner - reel.position(elapsed)) * stripHeight }
        for ((index, reel) in landed) {
            val since = reel.prize.hit.sinceBlow(elapsed - reel.stopMs)
            at(context, winnerX(reel), centreY(index), 1f) { drawRing(context, reel, stripHeight, since) }
            at(context, winnerX(reel), centreY(index), winnerScale(since)) { drawGlow(context, reel, stripHeight) }
        }
        for ((index, reel) in landed) {
            at(context, winnerX(reel), centreY(index), winnerScale(reel.prize.hit.sinceBlow(elapsed - reel.stopMs))) {
                drawWinner(context, reel, stripHeight)
            }
        }
        timeline.reels.forEachIndexed { index, reel ->
            // Until it lands a reel only says what it is for.
            val boost = if (reel.prize.boost > 1) "${reel.prize.boost}x" else ""
            val stopped = reel.stopped(elapsed)
            if (!stopped && boost.isEmpty()) return@forEachIndexed
            val name = listOf(DyeCatalog.displayNameOr(reel.prize.dyeId), boost).filter { it.isNotEmpty() }.joinToString(" · ")
            val text = if (!stopped) boost else if (reel.prize.wanted) "$WANTED_MARK $name $WANTED_MARK" else name
            val nameY = rowTop(index) + stripHeight + NAME_GAP + font.lineHeight / 2f
            val punch = if (stopped) impact(reel.prize.hit.sinceBlow(elapsed - reel.stopMs), NAME_PUNCH_MS).pow(2) else 0f
            at(context, centreX, nameY, 1f + (NAME_PUNCH_SCALE - 1f) * punch) {
                onPlate(context, text, 0, -font.lineHeight / 2, boostColor(reel.prize.boost))
            }
        }
        val hint = if (elapsed < timeline.resultMs) SKIP_HINT else CLOSE_HINT
        onPlate(context, hint, width, height - font.lineHeight - NAME_GAP, UiTheme.Colors.TEXT_PRIMARY)

        context.nextStratum()
        for ((index, reel) in landed) {
            val since = elapsed - reel.stopMs
            reel.prize.hit.force.blowsMs.forEachIndexed { blow, atMs ->
                if (since >= atMs) {
                    drawSparks(
                        context, sparks[index][blow], dyeColor(reel.prize.dyeId), centreX, centreY(index), since - atMs,
                    )
                }
            }
            val colors = landed.map { dyeColor(it.value.prize.dyeId) } + boostColor(BOOST_3X_MULTIPLIER)
            drawConfetti(context, confetti[index], width, height, since, colors)
        }
    }

    /** Runs [draw] with ([x], [y]) as the origin, [scale] times as large. */
    private inline fun at(context: GuiGraphicsExtractor, x: Float, y: Float, scale: Float, draw: () -> Unit) {
        val pose = context.pose()
        pose.pushMatrix()
        pose.translate(x, y)
        pose.scale(scale, scale)
        draw()
        pose.popMatrix()
    }

    private fun drawTint(context: GuiGraphicsExtractor, width: Int, height: Int, elapsed: Long) {
        for (reel in timeline.reels) {
            val tint = (if (reel.is3x) TINT_3X_ALPHA else TINT_ALPHA) *
                impact(reel.prize.hit.sinceBlow(elapsed - reel.stopMs), TINT_MS).pow(2)
            if (tint > 0f) UiDraw.fillRect(context, 0, 0, width, height, argb(dyeColor(reel.prize.dyeId), tint))
        }
    }

    private fun drawStarburst(
        context: GuiGraphicsExtractor, reel: RevealReel, x: Float, y: Float, diagonal: Float, since: Long,
        strength: Float,
    ) {
        val color = dyeColor(reel.prize.dyeId)
        val wanted = reel.prize.wanted
        if (reel.is3x) {
            val boost = boostColor(reel.prize.boost)
            if (wanted) {
                val jump = BURST_JACKPOT_JUMP * impact(RevealHit.JACKPOT.sinceBlow(since), BURST_JUMP_MS).pow(2)
                drawBurstLayer(
                    context, BURST_JACKPOT_LAYER, lighten(boost, BURST_CORE_LIGHTEN), strength, x, y, diagonal, since, 1f + jump,
                )
            }
            drawBurstLayer(context, BURST_BOOST_LAYER, boost, strength, x, y, diagonal, since)
            drawBurstLayer(context, BURST_DYE_LAYER, lighten(color, BURST_DYE_LIGHTEN), strength, x, y, diagonal, since)
            drawBurstLayer(context, BURST_CORE_LAYER, lighten(boost, BURST_CORE_LIGHTEN), strength, x, y, diagonal, since)
        } else if (wanted) {
            drawBurstLayer(
                context, BURST_WANTED_LAYER, color, strength * impact(since, BURST_WANTED_MS), x, y, diagonal, since,
            )
        } else {
            drawBurstLayer(context, BURST_SMALL_LAYER, color, strength * impact(since, BURST_SMALL_MS), x, y, diagonal, since)
        }
    }

    private fun drawBurstLayer(
        context: GuiGraphicsExtractor, layer: BurstLayer, color: Int, fade: Float, x: Float, y: Float,
        diagonal: Float, since: Long, size: Float = 1f,
    ) {
        if (fade <= 0f) return
        val radius = (layer.radius * diagonal).roundToInt()
        at(context, x, y, burstScale(since) * size) {
            context.pose().rotate(since / layer.turnMs * 2 * PI.toFloat())
            UiDraw.blitStretched(
                context, STARBURST, -radius, -radius, 2 * radius, 2 * radius, STARBURST_PX, STARBURST_PX,
                tint = argb(color, layer.alpha * fade),
            )
        }
    }

    /** One [width]×[height] strip around the origin, darkened by [dim] while another one is about to stop. */
    private fun drawStrip(
        context: GuiGraphicsExtractor, reel: RevealReel, width: Int, height: Int, elapsed: Long, dim: Float,
        flashes: Boolean,
    ) {
        val stopped = reel.stopped(elapsed)
        val position = reel.position(elapsed)
        val left = -width / 2
        val y = -height / 2
        val reach = width / 2f / height + 1

        UiDraw.fillRect(context, left, y, width, height, UiTheme.Colors.CARD_BACKGROUND)
        if (reel.is3x) UiDraw.fillRect(context, left, y, width, height, argb(boostColor(reel.prize.boost), GOLD_STRIP_ALPHA))
        // One pixel more: the scissor rounds down when the strip is zoomed or shaken.
        context.enableScissor(left, y, left + width + 1, y + height + 1)
        val pose = context.pose()
        val visible = floor(position - reach).toInt()..ceil(position + reach).toInt()
        for (i in visible) {
            val dyeId = reel.tiles.getOrNull(i) ?: continue
            // Moved by the matrix, not by whole pixels, so a reel that has almost stopped still glides.
            pose.pushMatrix()
            pose.translate((i - position) * height - height / 2f, y.toFloat())
            drawTile(context, dyeId, height, dimmed = stopped)
            pose.popMatrix()
        }
        drawEdges(context, left, y, width, height)
        UiDraw.fillRect(context, left + width, y, 1, height, argb(COVER_RGB, 1f))
        if (dim > 0f) UiDraw.fillRect(context, left, y, width, height, argb(COVER_RGB, dim))
        val flash = FLASH_ALPHA * impact(elapsed - reel.stopMs, FLASH_MS)
        if (flashes && flash > 0f) UiDraw.fillRect(context, left, y, width, height, argb(WHITE_RGB, flash))
        context.disableScissor()

        if (reel.is3x) {
            UiDraw.strokeRect(
                context, left - MARKER_WIDTH, y - MARKER_WIDTH, width + 2 * MARKER_WIDTH, height + 2 * MARKER_WIDTH,
                boostColor(reel.prize.boost), MARKER_WIDTH,
            )
        } else {
            UiDraw.strokeRect(context, left - 1, y - 1, width + 2, height + 2, UiTheme.Colors.CARD_BORDER)
        }
        if (!stopped) drawMarker(context, position, y, height)
    }

    /** The marker, knocked outward each time the edge between two tiles passes it. */
    private fun drawMarker(context: GuiGraphicsExtractor, position: Float, y: Int, height: Int) {
        val pastEdge = position + 0.5f - floor(position + 0.5f)
        val kick = (MARKER_KICK_PX * (1f - pastEdge / MARKER_KICK_TILES).coerceAtLeast(0f)).roundToInt()
        UiDraw.fillRect(
            context, -MARKER_WIDTH / 2, y - 2 - kick, MARKER_WIDTH, height + 4 + 2 * kick,
            argb(lighten(MARKER_ARGB, kick / MARKER_KICK_PX), 1f),
        )
    }

    private fun drawRing(context: GuiGraphicsExtractor, reel: RevealReel, size: Int, since: Long) {
        val left = impact(since, RING_MS)
        if (left <= 0f) return
        val reach = (size * (if (reel.is3x) RING_3X_REACH else RING_REACH) * (1f - left * left)).roundToInt()
        val half = size / 2 + reach
        UiDraw.strokeRect(context, -half, -half, 2 * half, 2 * half, argb(boostColor(reel.prize.boost), left), MARKER_WIDTH)
    }

    private fun drawGlow(context: GuiGraphicsExtractor, reel: RevealReel, size: Int) {
        for (step in 1..GLOW_STEPS) {
            val out = size / 2 + step * GLOW_STEP_PX
            UiDraw.fillRect(context, -out, -out, 2 * out, 2 * out, argb(dyeColor(reel.prize.dyeId), GLOW_ALPHA))
        }
    }

    /** The dye a reel landed on, around the origin. */
    private fun drawWinner(context: GuiGraphicsExtractor, reel: RevealReel, size: Int) {
        val half = size / 2
        UiDraw.fillRect(context, -half, -half, size, size, argb(COVER_RGB, 1f))
        val pose = context.pose()
        pose.pushMatrix()
        pose.translate(-half.toFloat(), -half.toFloat())
        drawTile(context, reel.prize.dyeId, size, dimmed = false)
        pose.popMatrix()
        UiDraw.strokeRect(context, -half, -half, size, size, boostColor(reel.prize.boost), MARKER_WIDTH)
    }

    private fun drawSparks(
        context: GuiGraphicsExtractor, sparks: List<Spark>, color: Int, x: Float, y: Float, since: Long,
    ) {
        for (spark in sparks) {
            val alpha = spark.alpha(since)
            if (alpha <= 0f) continue
            at(context, x + spark.x(since), y + spark.y(since), 1f) {
                UiDraw.fillRect(
                    context, -spark.size / 2, -spark.size / 2, spark.size, spark.size,
                    argb(lighten(color, spark.tint), alpha),
                )
            }
        }
    }

    private fun drawConfetti(
        context: GuiGraphicsExtractor, confetti: List<Confetti>, width: Int, height: Int, since: Long, colors: List<Int>,
    ) {
        val pose = context.pose()
        for (piece in confetti) {
            val y = piece.y(since)
            if (y < 0f || y > height) continue
            // Only the dyes that landed, so it doesn't tell what is still spinning.
            val color = colors[piece.color % colors.size]
            pose.pushMatrix()
            pose.translate(piece.x(since, width), y)
            pose.rotate(piece.angle(since))
            UiDraw.fillRect(
                context, -CONFETTI_WIDTH / 2, -CONFETTI_HEIGHT / 2, CONFETTI_WIDTH, CONFETTI_HEIGHT,
                argb(lighten(color, 0.3f), CONFETTI_ALPHA),
            )
            pose.popMatrix()
        }
    }

    /** One [size]×[size] tile at the origin: the dye's art over a bar in its color, like a case item's rarity. */
    private fun drawTile(context: GuiGraphicsExtractor, dyeId: String, size: Int, dimmed: Boolean) {
        val inner = size - TILE_GAP
        UiDraw.fillRect(context, TILE_GAP / 2, 0, inner, size, UiTheme.Colors.ICON_BOX_TINT)
        UiDraw.fillRect(
            context, TILE_GAP / 2, size - RARITY_BAR_HEIGHT, inner, RARITY_BAR_HEIGHT, argb(dyeColor(dyeId), 1f),
        )

        val imageId = DyeSprites.spriteId(dyeId)
        val art = size - RARITY_BAR_HEIGHT - 2 * SPRITE_INSET
        ImageTextureManager.currentFrameIdentifier(imageId, 0L, false)?.let { texture ->
            UiDraw.blitStretched(
                context, texture, (size - art) / 2, SPRITE_INSET, art, art,
                ImageTextureManager.widthOf(imageId), ImageTextureManager.heightOf(imageId),
            )
        }
        if (dyeId in wanted) {
            UiDraw.drawText(
                context, Minecraft.getInstance().font, WANTED_MARK, WANTED_MARK_INSET, WANTED_MARK_INSET, MARKER_ARGB,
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

    /** [text] in the middle of [width], on a dark plate. */
    private fun onPlate(context: GuiGraphicsExtractor, text: String, width: Int, y: Int, argb: Int) {
        val font = Minecraft.getInstance().font
        val plateWidth = font.width(text) + 2 * PLATE_PADDING
        UiDraw.fillRect(
            context, (width - plateWidth) / 2, y - 1, plateWidth, font.lineHeight + 1, argb(COVER_RGB, PLATE_ALPHA),
        )
        UiDraw.drawText(
            context, font, text, 0, y, argb,
            availableWidth = width, alignment = HorizontalAlignment.CENTER,
        )
    }

    companion object {
        /** Start revealing [rotation] at [nowMs] to a player who wants the dyes in [wanted]; `null` when it has no dyes. */
        fun start(rotation: DyeRotation, wanted: Set<String>, nowMs: Long): RevealView? =
            RevealTimeline.of(rotation, DyeThemeColors.COLORS.keys.toList(), wanted = wanted)
                ?.let { RevealView(rotation, it, wanted, nowMs) }
    }
}
