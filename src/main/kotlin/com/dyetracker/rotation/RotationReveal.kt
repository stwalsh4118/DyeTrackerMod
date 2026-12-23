package com.dyetracker.rotation

import com.dyetracker.client.showScreen
import com.dyetracker.config.ConfigManager
import com.dyetracker.data.DyeRotation
import com.dyetracker.menu.MenuOpenRequest
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Util

/** How long Vincent's menu stays covered when it is never read. */
private const val COVER_TIMEOUT_MS = 2_000L

/** A menu opened again this soon after closing (Hypixel resends it, or the window was resized) keeps the reveal. */
private const val REOPEN_MS = 1_000L

/** The sounds stop this soon after the menu closed; a menu that is only resent is back before that. */
private const val SILENCE_AFTER_MS = 250L

/**
 * Plays the case-opening reveal (PBI 95) over Vincent's "Dyes" menu the first time the player opens
 * it after the rotation changed. The menu stays open underneath; it is covered from its first frame
 * when a new rotation is due, so the dyes aren't given away before the reels stop. Client thread only.
 */
object RotationReveal {

    /** The running reveal, or `null`. */
    private var view: RevealView? = null

    /** Until when the menu is covered while it loads; `0` when it isn't. */
    private var coveredUntilMs = 0L

    /** The menu the reveal is on, and when the last one closed. */
    private var screen: Screen? = null
    private var closedAtMs = 0L

    private val replayRequest = MenuOpenRequest()

    fun register() {
        // A hovered item's tooltip is drawn over everything, so it would name the dye.
        ItemTooltipCallback.EVENT.register { _, _, _, lines -> if (isShowing()) lines.clear() }
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            if (replayRequest.consume()) replay(client)
            silenceWhenGone()
        }
    }

    /** Stops the reveal's sounds once it is over or its menu closed. */
    private fun silenceWhenGone() {
        val running = view ?: return
        val nowMs = Util.getMillis()
        if (running.isOver(nowMs) || (screen == null && nowMs - closedAtMs > SILENCE_AFTER_MS)) running.silence()
    }

    /** Vincent's "Dyes" menu opened, or was laid out again after a resize. */
    fun onMenuOpened(menu: Screen) {
        val nowMs = Util.getMillis()
        val reopened = screen === menu || (screen == null && nowMs - closedAtMs <= REOPEN_MS)
        if (!reopened) reset()
        screen = menu
        if (!ConfigManager.isRotationRevealEnabled()) return
        if (view == null && expectsNewRotation(ConfigManager.getDyeRotation(), System.currentTimeMillis())) {
            coveredUntilMs = nowMs + COVER_TIMEOUT_MS
        }

        ScreenEvents.afterExtract(menu).register { _, context, _, _, _ -> draw(context, menu) }
        ScreenEvents.remove(menu).register { _ ->
            if (screen === menu) {
                screen = null
                closedAtMs = Util.getMillis()
            }
        }
        ScreenMouseEvents.allowMouseClick(menu).register { _, _ -> !takeClick() }
        ScreenMouseEvents.allowMouseRelease(menu).register { _, _ -> !isShowing() }
        ScreenMouseEvents.allowMouseScroll(menu).register { _, _, _, _, _ -> !isShowing() }
        // Esc still closes the menu. Other keys don't skip: a held one repeats, and would skip it all.
        ScreenKeyboardEvents.allowKeyPress(menu).register { _, event -> event.isEscape() || !isShowing() }
    }

    /** The open menu showed [rotation]; reveal it when it [isNew], else uncover the menu. */
    fun onMenuRead(rotation: DyeRotation, isNew: Boolean) {
        coveredUntilMs = 0L
        if (isNew && screen != null && ConfigManager.isRotationRevealEnabled()) {
            view = RevealView.start(rotation, ConfigManager.wantedDyes(), Util.getMillis())
        }
    }

    /** Play the last captured rotation's reveal again on the next tick; `false` when there is none. */
    fun requestReplay(): Boolean {
        if (ConfigManager.getDyeRotation()?.isEmpty() != false) return false
        replayRequest.request()
        return true
    }

    private fun replay(client: Minecraft) {
        val rotation = ConfigManager.getDyeRotation() ?: return
        RevealView.start(rotation, ConfigManager.wantedDyes(), Util.getMillis())?.let { client.showScreen(RevealScreen(it)) }
    }

    private fun isShowing(): Boolean =
        screen != null && (view?.isOver(Util.getMillis()) == false || Util.getMillis() < coveredUntilMs)

    /** Whether the reveal took a click, so the menu under it doesn't get it. */
    private fun takeClick(): Boolean {
        if (!isShowing()) return false
        view?.advance(Util.getMillis())
        return true
    }

    private fun draw(context: GuiGraphicsExtractor, menu: Screen) {
        if (!isShowing()) return
        context.nextStratum()
        val running = view
        if (running != null) running.draw(context, menu.width, menu.height, Util.getMillis())
        else drawRevealCover(context, menu.width, menu.height)
    }

    private fun reset() {
        view?.silence()
        view = null
        coveredUntilMs = 0L
    }
}

/** The reveal on its own, for `/dyetracker reveal`; closes when it is over. */
private class RevealScreen(private val view: RevealView) : Screen(Component.literal("Rotation reveal")) {

    override fun isPauseScreen(): Boolean = false

    override fun removed() {
        view.silence()
        super.removed()
    }

    override fun tick() {
        super.tick()
        if (view.isOver(Util.getMillis())) onClose()
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        view.advance(Util.getMillis())
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean = !event.isEscape() || super.keyPressed(event)

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        view.draw(context, width, height, Util.getMillis())
    }
}
