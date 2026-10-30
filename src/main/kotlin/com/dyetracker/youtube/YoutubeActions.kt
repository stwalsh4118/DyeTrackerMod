package com.dyetracker.youtube

import com.dyetracker.client.currentScreen
import com.dyetracker.client.showScreen
import com.dyetracker.config.ConfigManager
import com.dyetracker.menu.MenuOpenRequest
import net.dimaskama.mcef.api.MCEFApi.Initialization.Stage
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** The line sent when Chromium has started. */
internal const val YOUTUBE_READY_LINE = "YouTube: ready."

/** The line sent when Chromium failed to start. */
internal const val YOUTUBE_FAILED_LINE = "YouTube: Chromium failed to start. See latest.log."

/** The line sent when a YouTube action needs the feature on. */
internal const val YOUTUBE_OFF_LINE = "YouTube is off. Turn it on with /dyetracker youtube on"

private const val STARTING_LINE = "YouTube: starting Chromium…"

/**
 * The chat line for Chromium start-up [stage], or null for a stage with no line of its own.
 * DONE has none: MCEF also reports DONE when start-up fails, so the final line comes from the
 * start-up future ([YOUTUBE_READY_LINE] or [YOUTUBE_FAILED_LINE]).
 */
internal fun progressLine(stage: Stage): String? = when (stage) {
    Stage.DOWNLOADING -> "YouTube: downloading Chromium…"
    Stage.EXTRACTING -> "YouTube: extracting Chromium…"
    Stage.INSTALL, Stage.INITIALIZING -> STARTING_LINE
    Stage.NOT_STARTED, Stage.DONE -> null
}

/**
 * The player-facing YouTube actions (PBI 83), shared by the `/dyetracker youtube` commands and,
 * later, the menu's Settings tab. Results go to a [feedback] function on the client thread.
 */
object YoutubeActions {

    private const val ON_LINE = "YouTube: on."
    private const val OFF_LINE = "YouTube: off."
    private const val PLAYING_LINE = "YouTube: playing."
    private const val WIDGET_SHOWN_LINE = "YouTube widget: shown."
    private const val WIDGET_HIDDEN_LINE = "YouTube widget: hidden."

    /** Pauses the relay page's player; a no-op on a page without the relay's API. */
    private const val PAUSE_JS = "window.dyetracker&&window.dyetracker.pause()"

    private val openRequest = MenuOpenRequest()

    /** Where start-up progress goes, while a start-up begun by [turnOn] is reported; else null. */
    private var progressFeedback: ((Component) -> Unit)? = null

    /** The last progress line sent, so a stage change that keeps the same line sends nothing. */
    private var lastProgressLine: String? = null

    /**
     * Register the tick listener that opens a requested control screen and reports start-up
     * progress. Call once at client init; it touches nothing of MCEF until the player turns
     * YouTube on.
     */
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            if (openRequest.consume() && canOpenOver(client.currentScreen())) {
                client.showScreen(YoutubeScreen(null))
            }
            reportProgress()
        }
    }

    /** Turn YouTube on and start Chromium, reporting its start-up stages to [feedback]. */
    fun turnOn(feedback: (Component) -> Unit) {
        ConfigManager.setYoutubeEnabled(true)
        YoutubeBrowser.startInitialization()
        feedback(Component.literal(ON_LINE).withStyle(ChatFormatting.GREEN))
        progressFeedback = feedback
        lastProgressLine = null
    }

    /**
     * Turn YouTube off and pause the video. A load still waiting for Chromium is dropped and
     * start-up progress stops being reported, so nothing plays or reports after "off".
     */
    fun turnOff(feedback: (Component) -> Unit) {
        ConfigManager.setYoutubeEnabled(false)
        YoutubeBrowser.cancelPendingLoad()
        progressFeedback = null
        YoutubeBrowser.runJs(PAUSE_JS)
        feedback(Component.literal(OFF_LINE).withStyle(ChatFormatting.YELLOW))
    }

    /**
     * Play the YouTube link [text] (any form [YoutubeLink.parse] reads) on the relay page, starting
     * Chromium if this session hasn't yet; the load waits for Chromium to be ready. Saves the
     * trimmed text as the last link. Returns false, after sending why to [feedback], when YouTube
     * is off or [text] isn't a link.
     */
    fun playLink(text: String, feedback: (Component) -> Unit): Boolean {
        if (!ConfigManager.isYoutubeEnabled()) {
            feedback(Component.literal(YOUTUBE_OFF_LINE).withStyle(ChatFormatting.YELLOW))
            return false
        }
        val link = YoutubeLink.parse(text)
        if (link == null) {
            feedback(Component.literal(YoutubeConstants.INVALID_LINK_MESSAGE).withStyle(ChatFormatting.RED))
            return false
        }
        YoutubeBrowser.startInitialization()
        YoutubeBrowser.load(YoutubeLink.relayUrl(ConfigManager.youtubeRelayBase(), link, autoplay = true))
        ConfigManager.setYoutubeLastLink(text.trim())
        feedback(Component.literal(PLAYING_LINE).withStyle(ChatFormatting.GREEN))
        return true
    }

    /**
     * Show or hide the HUD panel by flipping its saved placement's `visible`, sending the new state
     * to [feedback]. Sends the off line instead when YouTube is off.
     */
    fun toggleWidget(feedback: (Component) -> Unit) {
        if (!ConfigManager.isYoutubeEnabled()) {
            feedback(Component.literal(YOUTUBE_OFF_LINE).withStyle(ChatFormatting.YELLOW))
            return
        }
        val visible = !(ConfigManager.youtubePlacements.all().firstOrNull()?.visible ?: YoutubeWidgetConfig().visible)
        YoutubePlacementEditor.setVisible(YoutubeConstants.WIDGET_ID, visible)
        val line = if (visible) {
            Component.literal(WIDGET_SHOWN_LINE).withStyle(ChatFormatting.GREEN)
        } else {
            Component.literal(WIDGET_HIDDEN_LINE).withStyle(ChatFormatting.YELLOW)
        }
        feedback(line)
    }

    /**
     * Open the control screen on the next client tick. A command can't open it itself: the chat
     * screen that ran the command closes itself right after, closing the new screen too.
     */
    fun requestOpenScreen() {
        openRequest.request()
    }

    /** The control screen opens over no screen or the chat that ran the command, never over another screen. */
    private fun canOpenOver(screen: Screen?): Boolean = screen == null || screen is ChatScreen

    /** Send the next start-up line to [progressFeedback], then the final line once start-up ends. */
    private fun reportProgress() {
        val feedback = progressFeedback ?: return
        val initialization = YoutubeBrowser.initialization() ?: return
        val future = initialization.future
        if (future.isDone) {
            progressFeedback = null
            val line = if (future.isCompletedExceptionally) {
                Component.literal(YOUTUBE_FAILED_LINE).withStyle(ChatFormatting.RED)
            } else {
                Component.literal(YOUTUBE_READY_LINE).withStyle(ChatFormatting.GREEN)
            }
            feedback(line)
            return
        }
        val line = progressLine(initialization.stage) ?: return
        if (line == lastProgressLine) return
        lastProgressLine = line
        feedback(Component.literal(line).withStyle(ChatFormatting.GRAY))
    }
}
