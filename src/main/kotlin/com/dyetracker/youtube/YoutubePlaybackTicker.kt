package com.dyetracker.youtube

import com.dyetracker.client.currentScreen
import com.dyetracker.client.isHudHidden
import com.dyetracker.config.ConfigManager
import com.dyetracker.menu.DyeTrackerMenuScreen
import com.dyetracker.ui.edit.WidgetEditScreen
import com.dyetracker.ui.picker.DyePickerScreen
import com.dyetracker.ui.theme.ThemeScreen
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen

/** Pauses the relay page's player if it is playing, holding it for [SHOW_JS]. */
private val HIDE_JS = relayJs("hide()")

/** Resumes the relay page's player only if [HIDE_JS] paused it. */
private val SHOW_JS = relayJs("show()")

/** The script that sets the relay page's player to [volume] percent. */
private fun setVolumeJs(volume: Int): String = relayJs("setVolume($volume)")

/**
 * The script to run on a tick of the load resync window: [HIDE_JS] while [resyncTicksLeft] is
 * above 0 and the player isn't [shown] or YouTube isn't [enabled], else null. Repeating `hide()`
 * is safe: it does nothing on a page that isn't playing, and keeps what an earlier `hide()` paused.
 */
internal fun resyncJs(resyncTicksLeft: Int, shown: Boolean, enabled: Boolean): String? =
    HIDE_JS.takeIf { resyncTicksLeft > 0 && (!shown || !enabled) }

/**
 * The last link to load paused on join: [lastLink] parsed, without its start time so the relay
 * page's saved spot wins (Q28), when YouTube is [enabled] and no load was issued this session
 * ([loadIssued]); else null.
 */
internal fun restoreLink(enabled: Boolean, loadIssued: Boolean, lastLink: String): YoutubeLink? {
    if (!enabled || loadIssued) return null
    return YoutubeLink.parse(lastLink)?.withoutStart()
}

/**
 * Makes YouTube playback follow what's on screen (PBI 83). Each client tick, once Chromium is ready:
 * sends the relay page `hide()` when the player stops being on screen and `show()` when it is back
 * ([YoutubePlayback.panelShown]); sends the volume when it changes; and, after a join, loads the
 * last link paused once per client session. For [YoutubeConstants.LOAD_RESYNC_TICKS] after each
 * load it also resends `hide()` while the player isn't on screen ([resyncJs]): a new page plays
 * whatever the old one's state, and a script sent while it loads is lost. While Chromium isn't
 * ready it does nothing, so the show state is kept, and the resync window waits, until it is.
 */
object YoutubePlaybackTicker {

    private val tracker = ShowHideTracker()

    /** The volume last sent to the page, by script or in a load's URL; null before the first. */
    private var lastSentVolume: Int? = null

    /** Ticks left in the resync window after the last load; 0 when none is open. */
    private var resyncTicksLeft = 0

    /** True from a join with YouTube on until the restore below has had its one try. */
    private var restorePending = false

    /** True once the restore has had its try this client session. */
    private var restoreTried = false

    /** Register the tick and join listeners. Call once at client init. */
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        ClientPlayConnectionEvents.JOIN.register { _, _, client -> client.execute(::onJoin) }
    }

    /** Whether the player is on screen right now ([YoutubePlayback.panelShown] for [client]). */
    fun isShownNow(client: Minecraft): Boolean {
        val screen = client.currentScreen()
        return YoutubePlayback.panelShown(
            enabled = ConfigManager.isYoutubeEnabled(),
            inWorld = client.level != null,
            hudHidden = client.isHudHidden(),
            widgetVisible = ConfigManager.youtubePlacement().visible,
            controlScreenOpen = screen is YoutubeScreen,
            editScreenOpen = screen is WidgetEditScreen,
            menuOpen = isMenuScreen(screen),
        )
    }

    /**
     * True for the DyeTracker menu and the mod screens drawn on its near-opaque menu background
     * (the Theme screen and the dye picker): they cover the panel, so the player counts as not
     * shown while one is open (Q29).
     */
    private fun isMenuScreen(screen: Screen?): Boolean =
        screen is DyeTrackerMenuScreen || screen is ThemeScreen || screen is DyePickerScreen

    /** Count the player as not shown, without sending `hide()`: for "off", which pauses it itself. */
    fun resetShown() {
        tracker.reset()
    }

    /**
     * Record that a page load was issued with [volume] in its URL, so the volume isn't sent again,
     * and open the resync window.
     */
    fun loadIssued(volume: Int) {
        lastSentVolume = volume
        resyncTicksLeft = YoutubeConstants.LOAD_RESYNC_TICKS
    }

    /**
     * On join with YouTube on, start Chromium and queue the restore. Never starts a download: with
     * Chromium missing (deleted by hand) and not already starting, it does nothing and the panel
     * shows "Not installed".
     */
    private fun onJoin() {
        if (!ConfigManager.isYoutubeEnabled()) return
        if (!YoutubeBrowser.chromiumAvailable()) return
        YoutubeBrowser.startInitialization()
        if (!restoreTried) restorePending = true
    }

    private fun tick(client: Minecraft) {
        if (!YoutubeBrowser.isReady()) return
        restoreLastLink()
        val shown = isShownNow(client)
        when (tracker.update(shown)) {
            ShowEdge.HIDE -> YoutubeBrowser.runJs(HIDE_JS)
            ShowEdge.SHOW -> YoutubeBrowser.runJs(SHOW_JS)
            null -> {}
        }
        if (resyncTicksLeft > 0) {
            resyncJs(resyncTicksLeft, shown, ConfigManager.isYoutubeEnabled())?.let(YoutubeBrowser::runJs)
            resyncTicksLeft--
        }
        val volume = YoutubeActions.currentVolume()
        if (volume != lastSentVolume) {
            YoutubeBrowser.runJs(setVolumeJs(volume))
            lastSentVolume = volume
        }
    }

    /** Load the last link paused, the first time Chromium is ready after a join with nothing loaded. */
    private fun restoreLastLink() {
        if (!restorePending) return
        restorePending = false
        restoreTried = true
        val link = restoreLink(
            ConfigManager.isYoutubeEnabled(),
            YoutubeBrowser.wasLoaded(),
            ConfigManager.youtubeLastLink(),
        ) ?: return
        YoutubeActions.loadLink(link, autoplay = false)
    }
}
