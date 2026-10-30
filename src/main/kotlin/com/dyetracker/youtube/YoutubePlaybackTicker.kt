package com.dyetracker.youtube

import com.dyetracker.client.currentScreen
import com.dyetracker.client.isHudHidden
import com.dyetracker.config.ConfigManager
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft

/** Pauses the relay page's player if it is playing, holding it for [SHOW_JS]. */
private val HIDE_JS = relayJs("hide()")

/** Resumes the relay page's player only if [HIDE_JS] paused it. */
private val SHOW_JS = relayJs("show()")

/** The script that sets the relay page's player to [volume] percent. */
private fun setVolumeJs(volume: Int): String = relayJs("setVolume($volume)")

/**
 * The last link to load paused on join: [lastLink] parsed, when YouTube is [enabled] and no load
 * was issued this session ([loadIssued]); else null.
 */
internal fun restoreLink(enabled: Boolean, loadIssued: Boolean, lastLink: String): YoutubeLink? {
    if (!enabled || loadIssued) return null
    return YoutubeLink.parse(lastLink)
}

/**
 * Makes YouTube playback follow what's on screen (PBI 83). Each client tick, once Chromium is ready:
 * sends the relay page `hide()` when the player stops being on screen and `show()` when it is back
 * ([YoutubePlayback.panelShown]); sends the volume when it changes; and, after a join, loads the
 * last link paused once per client session. While Chromium isn't ready it does nothing, so the
 * show state is kept until it is.
 */
object YoutubePlaybackTicker {

    private val tracker = ShowHideTracker()

    /** The volume last sent to the page, by script or in a load's URL; null before the first. */
    private var lastSentVolume: Int? = null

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
        val placement = ConfigManager.youtubePlacements.all().firstOrNull() ?: YoutubeWidgetConfig()
        return YoutubePlayback.panelShown(
            enabled = ConfigManager.isYoutubeEnabled(),
            inWorld = client.level != null,
            hudHidden = client.isHudHidden(),
            widgetVisible = placement.visible,
            controlScreenOpen = client.currentScreen() is YoutubeScreen,
        )
    }

    /** Count the player as not shown, without sending `hide()`: for "off", which pauses it itself. */
    fun resetShown() {
        tracker.reset()
    }

    /** Record that the page got [volume] (in a load's URL), so it isn't sent again. */
    fun volumeSent(volume: Int) {
        lastSentVolume = volume
    }

    private fun onJoin() {
        if (!ConfigManager.isYoutubeEnabled()) return
        YoutubeBrowser.startInitialization()
        if (!restoreTried) restorePending = true
    }

    private fun tick(client: Minecraft) {
        if (!YoutubeBrowser.isReady()) return
        restoreLastLink()
        when (tracker.update(isShownNow(client))) {
            ShowEdge.HIDE -> YoutubeBrowser.runJs(HIDE_JS)
            ShowEdge.SHOW -> YoutubeBrowser.runJs(SHOW_JS)
            null -> {}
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
