package com.dyetracker.youtube

import com.dyetracker.DyeTrackerMod
import com.dyetracker.client.currentScreen
import com.dyetracker.client.showScreen
import com.dyetracker.config.ConfigManager
import com.dyetracker.menu.MenuOpenRequest
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundSource
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/** The line sent when Chromium has started. */
internal const val YOUTUBE_READY_LINE = "YouTube: ready."

/** The line sent when the player declines the Chromium download. */
internal const val YOUTUBE_STAYS_OFF_LINE = "YouTube: stays off."

/** The line sent when a YouTube action needs the feature on. */
internal const val YOUTUBE_OFF_LINE = "YouTube is off. Turn it on with /dyetracker youtube on"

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

/** [YoutubeConstants.FAILED_MESSAGE] as a chat line. */
private fun failedLine(): Component = Component.literal(YoutubeConstants.FAILED_MESSAGE).withStyle(ChatFormatting.RED)

/**
 * The player-facing YouTube actions (PBI 83), shared by the `/dyetracker youtube` commands, the
 * keybinds and the menu's Settings tab. Results go to a [feedback] function on the client thread.
 * An action begun from a screen passes it a `parent`: the screen the download dialog and the
 * control screen go back to.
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

    private val confirmRequest = MenuOpenRequest()

    /** Where the answer to the download dialog goes, from the action that asked for it. */
    private var confirmFeedback: ((Component) -> Unit)? = null

    /** What the action that asked for the download dialog does after "yes" turns YouTube on. */
    private var confirmOnYes: (() -> Unit)? = null

    /** The screen the download dialog goes back to, from the action that asked for it; null for what was open. */
    private var confirmParent: Screen? = null

    /** Where the ready line goes, while a start-up begun by [turnOn] is reported; else null. */
    private var progressFeedback: ((Component) -> Unit)? = null

    /** True once a failed start-up has sent [YoutubeConstants.FAILED_MESSAGE], so it is sent once. */
    private var failureReported = false

    /**
     * Register the tick listener that opens a requested control screen or download dialog and
     * reports how start-up ended. Call once at client init; it touches nothing of MCEF until the
     * player turns YouTube on.
     */
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            if (openRequest.consume() && canOpenOver(client.currentScreen())) {
                client.showScreen(YoutubeScreen(null))
            }
            if (confirmRequest.consume()) openConfirm(client)
            reportProgress()
        }
    }

    /**
     * Turn YouTube on as the player asked: at once when Chromium is installed or already starting,
     * else after the download dialog ([YoutubeConstants.CONFIRM_MESSAGE]) on the next client tick,
     * as a command can't open a screen itself. After a failed start-up this session it only sends
     * [YoutubeConstants.FAILED_MESSAGE]. The dialog goes back to [parent], or to what was open when
     * it is null.
     */
    fun requestTurnOn(parent: Screen? = null, feedback: (Component) -> Unit) {
        if (YoutubeBrowser.chromiumAvailable()) {
            turnOn(feedback)
            return
        }
        askToDownload(feedback, parent, onYes = null)
    }

    /**
     * Bare `/dyetracker youtube`: when YouTube is on, start Chromium if this session hasn't yet and
     * open the control screen. When Chromium would have to be downloaded, the download dialog asks
     * first, and "yes" opens the control screen. Sends the off line to [feedback] when YouTube is
     * off. With no [parent] (a command or key) the screen opens on the next tick and Esc closes it;
     * from a screen, pass that screen's [parent]: the control screen opens at once and Esc goes
     * back to [parent], and "no" in the dialog goes back to [parent] too.
     */
    fun openControlScreen(parent: Screen? = null, feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
        if (!YoutubeBrowser.chromiumAvailable()) {
            askToDownload(feedback, parent) { openScreen(parent) }
            return
        }
        YoutubeBrowser.startInitialization()
        openScreen(parent)
    }

    /**
     * Turn YouTube on and start Chromium, sending "ready" to [feedback] once it has started. After a
     * failed start-up this session it only sends [YoutubeConstants.FAILED_MESSAGE]: MCEF starts once
     * per process.
     */
    fun turnOn(feedback: (Component) -> Unit) {
        if (YoutubeBrowser.failed()) {
            feedback(failedLine())
            return
        }
        // Turning on again keeps Chromium: a `remove` waiting for the next start is cancelled.
        cancelPendingRemoval()
        ConfigManager.setYoutubeEnabled(true)
        YoutubeBrowser.startInitialization()
        feedback(Component.literal(ON_LINE).withStyle(ChatFormatting.GREEN))
        progressFeedback = feedback
    }

    /**
     * Turn YouTube off and pause the video. A load still waiting for Chromium is dropped and
     * start-up progress stops being reported, so nothing plays or reports after "off". The player
     * counts as not shown again, so a later "on" doesn't resume the video this paused.
     */
    fun turnOff(feedback: (Component) -> Unit) {
        disable()
        feedback(Component.literal(OFF_LINE).withStyle(ChatFormatting.YELLOW))
    }

    /**
     * Delete the downloaded Chromium, turning YouTube off and pausing the video first. Deletes it
     * now when Chromium hasn't started this session ([YoutubeSetupState.removeNow]); else, or when
     * deleting fails, marks it for deletion at the next start ([removePendingChromium]). Sends
     * [YoutubeConstants.NOT_INSTALLED_MESSAGE] to [feedback] when there is nothing to delete
     * ([hasChromiumFiles]).
     */
    fun remove(feedback: (Component) -> Unit) {
        if (!hasChromiumFiles()) {
            feedback(Component.literal(YoutubeConstants.NOT_INSTALLED_MESSAGE).withStyle(ChatFormatting.YELLOW))
            return
        }
        disable()
        val removed = YoutubeSetupState.removeNow(YoutubeBrowser.initializationStarted()) && deleteChromium()
        if (removed) {
            cancelPendingRemoval()
            feedback(Component.literal(YoutubeConstants.REMOVED_NOW).withStyle(ChatFormatting.GREEN))
        } else {
            ConfigManager.setYoutubeRemovePending(true)
            feedback(Component.literal(YoutubeConstants.REMOVED_ON_RESTART).withStyle(ChatFormatting.YELLOW))
        }
    }

    /** True when there is a Chromium for [remove] to delete: installed, or MCEF's folder is there. */
    fun hasChromiumFiles(): Boolean =
        YoutubeBrowser.chromiumInstalled() || Files.exists(YoutubeBrowser.mcefDir(), LinkOption.NOFOLLOW_LINKS)

    /**
     * Delete the Chromium a `remove` left for this start, clearing the mark once it is gone; on
     * failure it stays marked for the next start. Call first thing at client init, before MCEF can
     * have started.
     */
    fun removePendingChromium() {
        if (!ConfigManager.isYoutubeRemovePending()) return
        if (deleteChromium()) ConfigManager.setYoutubeRemovePending(false)
    }

    /**
     * Play the YouTube link [text] (any form [YoutubeLink.parse] reads) on the relay page, starting
     * Chromium if this session hasn't yet; the load waits for Chromium to be ready. Saves the
     * trimmed text as the last link. Returns false, after sending why to [feedback], when YouTube
     * is off or [text] isn't a link. When Chromium would have to be downloaded it returns false
     * and the download dialog asks first; "yes" then plays the link once Chromium is ready. The
     * dialog goes back to [parent], or to what was open when it is null.
     */
    fun playLink(text: String, parent: Screen? = null, feedback: (Component) -> Unit): Boolean {
        if (!requireEnabled(feedback)) return false
        val link = YoutubeLink.parse(text)
        if (link == null) {
            feedback(Component.literal(YoutubeConstants.INVALID_LINK_MESSAGE).withStyle(ChatFormatting.RED))
            return false
        }
        if (!YoutubeBrowser.chromiumAvailable()) {
            askToDownload(feedback, parent) { startLink(link, text, feedback) }
            return false
        }
        YoutubeBrowser.startInitialization()
        startLink(link, text, feedback)
        return true
    }

    /** Load [link] to play, save its raw [text] as the last link and tell [feedback]. */
    private fun startLink(link: YoutubeLink, text: String, feedback: (Component) -> Unit) {
        loadLink(link, autoplay = true)
        ConfigManager.setYoutubeLastLink(text.trim())
        feedback(Component.literal(PLAYING_LINE).withStyle(ChatFormatting.GREEN))
    }

    /**
     * Show or hide the HUD panel by flipping its saved placement's `visible`, sending the new state
     * to [feedback]. Sends the off line instead when YouTube is off.
     */
    fun toggleWidget(feedback: (Component) -> Unit) {
        if (!requireEnabled(feedback)) return
        val visible = !isWidgetVisible()
        YoutubePlacementEditor.setVisible(YoutubeConstants.WIDGET_ID, visible)
        val line = if (visible) {
            Component.literal(WIDGET_SHOWN_LINE).withStyle(ChatFormatting.GREEN)
        } else {
            Component.literal(WIDGET_HIDDEN_LINE).withStyle(ChatFormatting.YELLOW)
        }
        feedback(line)
    }

    /** Whether the HUD panel's saved placement is visible (visible before it has one). */
    fun isWidgetVisible(): Boolean =
        ConfigManager.youtubePlacements.all().firstOrNull()?.visible ?: YoutubeWidgetConfig().visible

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

    /** Open the control screen: at once over a [parent] screen, which Esc goes back to; else on the next tick. */
    private fun openScreen(parent: Screen?) {
        if (parent == null) {
            requestOpenScreen()
        } else {
            Minecraft.getInstance().showScreen(YoutubeScreen(parent))
        }
    }

    /**
     * Turn YouTube off, drop a load waiting for Chromium, stop reporting start-up, pause the video
     * and count the player as not shown.
     */
    private fun disable() {
        ConfigManager.setYoutubeEnabled(false)
        YoutubeBrowser.cancelPendingLoad()
        progressFeedback = null
        YoutubeBrowser.runJs(PAUSE_JS)
        YoutubePlaybackTicker.resetShown()
    }

    /**
     * Open the download dialog on the next client tick, as a command can't open a screen itself.
     * "Yes" turns YouTube on, starting the download, then runs [onYes]. The dialog goes back to
     * [parent], or to what is open when it is null.
     */
    private fun askToDownload(feedback: (Component) -> Unit, parent: Screen?, onYes: (() -> Unit)?) {
        confirmFeedback = feedback
        confirmOnYes = onYes
        confirmParent = parent
        confirmRequest.request()
    }

    /** Clear a `remove` waiting for the next start, when there is one. */
    private fun cancelPendingRemoval() {
        if (ConfigManager.isYoutubeRemovePending()) ConfigManager.setYoutubeRemovePending(false)
    }

    /** Delete MCEF's folder; false, with a warning in the log, when that fails. */
    private fun deleteChromium(): Boolean {
        val dir = YoutubeBrowser.mcefDir()
        return try {
            deleteChromiumDir(dir)
            true
        } catch (e: IOException) {
            DyeTrackerMod.warn("Could not delete Chromium at {}: {}", dir, e.message ?: e.javaClass.simpleName)
            false
        }
    }

    /**
     * Open the download dialog over whatever is open, going back to the asking action's parent
     * screen, or else to what was open (none for the chat that ran the command), once the player
     * answers.
     */
    private fun openConfirm(client: Minecraft) {
        val previous = confirmParent ?: client.currentScreen().takeUnless { it is ChatScreen }
        lateinit var dialog: ConfirmScreen
        dialog = ConfirmScreen(
            { yes -> onConfirmAnswer(client, dialog, previous, yes) },
            Component.literal(YoutubeConstants.CONFIRM_TITLE),
            Component.literal(YoutubeConstants.CONFIRM_MESSAGE),
        )
        client.showScreen(dialog)
    }

    /**
     * The download [dialog]'s answer: [yes] turns YouTube on and starts the download; no keeps it
     * off. Then back to [previous], unless the yes action opened a screen of its own (the control
     * screen asked for from a screen).
     */
    private fun onConfirmAnswer(client: Minecraft, dialog: Screen, previous: Screen?, yes: Boolean) {
        val feedback = confirmFeedback ?: ::sendToPlayer
        val onYes = confirmOnYes
        confirmFeedback = null
        confirmOnYes = null
        confirmParent = null
        if (yes) {
            turnOn(feedback)
            if (ConfigManager.isYoutubeEnabled()) onYes?.invoke()
        } else {
            ConfigManager.setYoutubeEnabled(false)
            feedback(Component.literal(YOUTUBE_STAYS_OFF_LINE).withStyle(ChatFormatting.YELLOW))
        }
        if (client.currentScreen() === dialog) client.showScreen(previous)
    }

    /** Send [line] to the player's chat; dropped when not in a world. */
    private fun sendToPlayer(line: Component) {
        Minecraft.getInstance().player?.sendSystemMessage(line)
    }

    /** True when YouTube is on; else sends the off line to [feedback] and returns false. */
    private fun requireEnabled(feedback: (Component) -> Unit): Boolean {
        if (ConfigManager.isYoutubeEnabled()) return true
        feedback(youtubeOffLine())
        return false
    }

    /** The control screen opens over no screen or the chat that ran the command, never over another screen. */
    private fun canOpenOver(screen: Screen?): Boolean = screen == null || screen is ChatScreen

    /**
     * Report how start-up ended: [YOUTUBE_READY_LINE] to [progressFeedback] once Chromium has
     * started, or [YoutubeConstants.FAILED_MESSAGE] once when it failed, to [progressFeedback] or,
     * for a start-up no command is waiting on, the player's chat. The stages in between show in the
     * HUD panel.
     */
    private fun reportProgress() {
        if (YoutubeBrowser.failed()) {
            reportFailure()
            return
        }
        val feedback = progressFeedback ?: return
        val future = YoutubeBrowser.initialization()?.future ?: return
        // A failed future is reported once YoutubeBrowser has recorded the failure, on a later tick.
        if (!future.isDone || future.isCompletedExceptionally) return
        progressFeedback = null
        feedback(Component.literal(YOUTUBE_READY_LINE).withStyle(ChatFormatting.GREEN))
    }

    private fun reportFailure() {
        if (failureReported) return
        failureReported = true
        val feedback = progressFeedback ?: ::sendToPlayer
        progressFeedback = null
        feedback(failedLine())
    }
}
