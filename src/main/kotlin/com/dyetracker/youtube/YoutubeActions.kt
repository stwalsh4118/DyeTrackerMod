package com.dyetracker.youtube

import com.dyetracker.client.currentScreen
import com.dyetracker.client.showScreen
import com.dyetracker.config.ConfigManager
import com.dyetracker.menu.MenuOpenRequest
import net.dimaskama.mcef.api.MCEFApi.Initialization.Stage
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundSource

/** The line sent when Chromium has started. */
internal const val YOUTUBE_READY_LINE = "YouTube: ready."

/** The line sent when Chromium failed to start. */
internal const val YOUTUBE_FAILED_LINE = "YouTube: Chromium failed to start. See latest.log."

/** The line sent when a YouTube action needs the feature on. */
internal const val YOUTUBE_OFF_LINE = "YouTube is off. Turn it on with /dyetracker youtube on"

private const val STARTING_LINE = "YouTube: starting Chromium…"

private const val SEEK_LINE_PREFIX = "YouTube: seek "
private const val SEEK_LINE_SUFFIX = " s."

/** Pauses the relay page's player. */
private val PAUSE_JS = relayJs("pause()")

/** Plays the relay page's player when paused, else pauses it. */
private val TOGGLE_JS = relayJs("toggle()")

/** [YOUTUBE_OFF_LINE] as the chat line a YouTube action sends when the feature is off. */
internal fun youtubeOffLine(): Component = Component.literal(YOUTUBE_OFF_LINE).withStyle(ChatFormatting.YELLOW)

/**
 * The script `/dyetracker youtube pause` runs: play/pause while the player is [shown], else only
 * pause, so the command never starts a video that isn't on screen.
 */
internal fun pauseCommandJs(shown: Boolean): String = if (shown) TOGGLE_JS else PAUSE_JS

/** The line a seek of [deltaSeconds] sends, such as "YouTube: seek +10 s.": a positive delta gets a `+`. */
internal fun seekLine(deltaSeconds: Int): String {
    val sign = if (deltaSeconds > 0) "+" else ""
    return SEEK_LINE_PREFIX + sign + deltaSeconds + SEEK_LINE_SUFFIX
}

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
    private const val PLAY_PAUSE_LINE = "YouTube: play/pause."
    private const val STOPPED_LINE = "YouTube: stopped."
    private const val VOLUME_LINE_PREFIX = "YouTube volume: "
    private const val VOLUME_LINE_SUFFIX = "%."

    /** Stops the relay page's player. */
    private val STOP_JS = relayJs("stop()")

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
     * start-up progress stops being reported, so nothing plays or reports after "off". The player
     * counts as not shown again, so a later "on" doesn't resume the video this paused.
     */
    fun turnOff(feedback: (Component) -> Unit) {
        ConfigManager.setYoutubeEnabled(false)
        YoutubeBrowser.cancelPendingLoad()
        progressFeedback = null
        YoutubeBrowser.runJs(PAUSE_JS)
        YoutubePlaybackTicker.resetShown()
        feedback(Component.literal(OFF_LINE).withStyle(ChatFormatting.YELLOW))
    }

    /**
     * Play the YouTube link [text] (any form [YoutubeLink.parse] reads) on the relay page, starting
     * Chromium if this session hasn't yet; the load waits for Chromium to be ready. Saves the
     * trimmed text as the last link. Returns false, after sending why to [feedback], when YouTube
     * is off or [text] isn't a link.
     */
    fun playLink(text: String, feedback: (Component) -> Unit): Boolean {
        if (!requireEnabled(feedback)) return false
        val link = YoutubeLink.parse(text)
        if (link == null) {
            feedback(Component.literal(YoutubeConstants.INVALID_LINK_MESSAGE).withStyle(ChatFormatting.RED))
            return false
        }
        YoutubeBrowser.startInitialization()
        loadLink(link, autoplay = true)
        ConfigManager.setYoutubeLastLink(text.trim())
        feedback(Component.literal(PLAYING_LINE).withStyle(ChatFormatting.GREEN))
        return true
    }

    /**
     * Show or hide the HUD panel by flipping its saved placement's `visible`, sending the new state
     * to [feedback]. Sends the off line instead when YouTube is off.
     */
    fun toggleWidget(feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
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
     * Play or pause the video ([pauseCommandJs]: only pause while it isn't on screen), sending the
     * result to [feedback], or the off line when YouTube is off.
     */
    fun togglePause(feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
        YoutubeBrowser.runJs(pauseCommandJs(YoutubePlaybackTicker.isShownNow(Minecraft.getInstance())))
        feedback(Component.literal(PLAY_PAUSE_LINE).withStyle(ChatFormatting.GREEN))
    }

    /**
     * Move the video [deltaSeconds] from where it is (negative is back), sending the result to
     * [feedback], or the off line when YouTube is off. Never plays: the relay page ignores a seek
     * while the video hasn't started and keeps a paused video paused.
     */
    fun seek(deltaSeconds: Int, feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
        YoutubeBrowser.runJs(YoutubePlayback.seekJs(deltaSeconds))
        feedback(Component.literal(seekLine(deltaSeconds)).withStyle(ChatFormatting.GREEN))
    }

    /** Stop the video, sending the result to [feedback], or the off line when YouTube is off. */
    fun stop(feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
        YoutubeBrowser.runJs(STOP_JS)
        feedback(Component.literal(STOPPED_LINE).withStyle(ChatFormatting.YELLOW))
    }

    /**
     * Save the player's own volume [percent] (0–100), sending the new value to [feedback], or the
     * off line when YouTube is off. The playback ticker sends it to the page on the next tick.
     */
    fun setVolume(percent: Int, feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
        ConfigManager.setYoutubeVolume(percent)
        val line = VOLUME_LINE_PREFIX + ConfigManager.youtubeVolume() + VOLUME_LINE_SUFFIX
        feedback(Component.literal(line).withStyle(ChatFormatting.GREEN))
    }

    /** The volume the player gets now: the saved volume scaled by Minecraft's master volume. */
    fun currentVolume(): Int {
        val master = Minecraft.getInstance().options.getSoundSourceVolume(SoundSource.MASTER)
        return YoutubePlayback.effectiveVolume(ConfigManager.youtubeVolume(), master)
    }

    /**
     * Load [link] on the relay page at [currentVolume], starting it when [autoplay]. A page load
     * resets the player's volume and the URL restores it, so the ticker counts this volume as sent,
     * and resends `hide()` for a while in case the player isn't on screen.
     */
    internal fun loadLink(link: YoutubeLink, autoplay: Boolean) {
        val volume = currentVolume()
        YoutubeBrowser.load(YoutubeLink.relayUrl(ConfigManager.youtubeRelayBase(), link, autoplay, volume))
        YoutubePlaybackTicker.loadIssued(volume)
    }

    /**
     * Open the control screen on the next client tick. A command can't open it itself: the chat
     * screen that ran the command closes itself right after, closing the new screen too.
     */
    fun requestOpenScreen() {
        openRequest.request()
    }

    /** True when YouTube is on; else sends the off line to [feedback] and returns false. */
    private fun requireEnabled(feedback: (Component) -> Unit): Boolean {
        if (ConfigManager.isYoutubeEnabled()) return true
        feedback(youtubeOffLine())
        return false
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
