package com.dyetracker.client

import com.dyetracker.DyeTrackerMod
import com.dyetracker.auth.LoginRenewer
import com.dyetracker.config.ConfigManager
import com.dyetracker.discord.DiscordPresence
import com.dyetracker.discord.SkyBlockTracker
import com.dyetracker.dyeprogress.DyeProgressHudFeature
import com.dyetracker.dyeprogress.DyeProgressPoller
import com.dyetracker.menu.MenuKeybind
import com.dyetracker.overlay.GifOverlayConfig
import com.dyetracker.overlay.GifHudFeature
import com.dyetracker.overlay.OverlayDecoder
import com.dyetracker.overlay.OverlayDownloader
import com.dyetracker.rotation.DyeSpriteLoader
import com.dyetracker.rotation.RotationHudFeature
import com.dyetracker.rotation.RotationReveal
import com.dyetracker.session.SessionHudFeature
import com.dyetracker.session.SessionTicker
import com.dyetracker.spotify.SpotifyHudFeature
import com.dyetracker.spotify.SpotifyIconLoader
import com.dyetracker.spotify.SpotifyPoller
import com.dyetracker.spotify.SpotifyTintProvider
import com.dyetracker.ui.bounce.BounceController
import com.dyetracker.ui.edit.EditModeKeybind
import com.dyetracker.ui.hud.HudWidgetHost
import com.dyetracker.ui.texture.ImageTextureManager
import com.dyetracker.youtube.YoutubeActions
import com.dyetracker.youtube.YoutubeBrowser
import com.dyetracker.youtube.YoutubeHudFeature
import com.dyetracker.youtube.YoutubeKeys
import com.dyetracker.youtube.YoutubePlaybackTicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents

/**
 * Client-only entry point. The common [DyeTrackerMod] entry handles config + commands +
 * sync; this class wires the client-only UI toolkit subsystem (HUD widget host + GIF feature
 * registration + keybind + startup hydration of persisted overlays).
 *
 * Lifecycle:
 *  - `onInitializeClient` starts the [HudWidgetHost], registers the GIF overlay HUD provider,
 *    and the `G` keybind eagerly so they are live before the first frame.
 *  - `CLIENT_STARTED` runs once the client finishes booting; we then iterate the persisted
 *    GIF overlays (`ConfigManager.gifPlacements`) and fetch+decode+upload each in the
 *    background so they reappear at their saved positions.
 *  - `CLIENT_STOPPING` releases every texture so dev hot-reloads don't leak VRAM.
 */
class DyeTrackerModClient : ClientModInitializer {

    private val overlayLoadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var startupLoadInvoked = false

    override fun onInitializeClient() {
        // Before any YouTube registration, so MCEF can't have loaded the Chromium a `remove` left (PBI 83).
        YoutubeActions.removePendingChromium()
        HudWidgetHost.register()
        // First provider: sets this frame's HUD tint before any widget is built (PBI 76).
        SpotifyTintProvider.register()
        GifHudFeature.register()
        DyeSpriteLoader.register()
        RotationHudFeature.register()
        RotationReveal.register()
        DyeProgressHudFeature.register()
        SpotifyIconLoader.register()
        SpotifyHudFeature.register()
        SessionHudFeature.register()
        // Last provider: providers draw in this order, and nothing may draw over the video (PBI 83).
        YoutubeHudFeature.register()
        EditModeKeybind.register()
        MenuKeybind.register()
        YoutubeKeys.register()
        DyeProgressPoller.start()
        SkyBlockTracker.register()
        SessionTicker.register()
        LoginRenewer.register()
        DiscordPresence.start()
        SpotifyPoller.start()
        // Tick and join listeners only: MCEF is first touched when the player turns YouTube on, or
        // joins a world with it on (PBI 83).
        YoutubeActions.register()
        YoutubePlaybackTicker.register()

        // Resume DVD-bounce mode in its persisted state before the first frame (PBI 38). Config is
        // already loaded by the common init; drift positions are seeded lazily on the first render.
        BounceController.setEnabled(ConfigManager.isBounceEnabled())

        ClientLifecycleEvents.CLIENT_STARTED.register { _ -> loadConfiguredOverlays() }
        ClientLifecycleEvents.CLIENT_STOPPING.register { _ ->
            // Cancel any in-flight restores so worker threads don't outlive the client
            // (matters mostly in dev hot-reload). `releaseAll` is then the source of
            // truth for texture cleanup; `clearAllFirstRenderMarks` is a defensive
            // belt-and-braces clear in case any release was scheduled to the render
            // thread but the executor drained early on stop.
            overlayLoadScope.cancel()
            DyeProgressPoller.stop()
            DiscordPresence.stop()
            SpotifyPoller.stop()
            // MCEF disposes its own Chromium app; we only close our browser.
            YoutubeBrowser.close()
            ImageTextureManager.releaseAll()
            HudWidgetHost.clearAllFirstRenderMarks()
        }

        DyeTrackerMod.info("DyeTracker client initialized (overlays subsystem)")
    }

    /**
     * Re-hydrate every persisted GIF overlay (via [ConfigManager.gifPlacements]) by re-running
     * the download → decode → upload pipeline. The downloader's on-disk cache makes this cheap
     * when the source URL hasn't changed since last run.
     */
    private fun loadConfiguredOverlays() {
        if (startupLoadInvoked) {
            DyeTrackerMod.debug("Overlay startup load already invoked; skipping re-entry")
            return
        }
        startupLoadInvoked = true
        val configured = ConfigManager.gifPlacements.all()
        if (configured.isEmpty()) {
            DyeTrackerMod.debug("No persisted overlays to restore")
            return
        }
        DyeTrackerMod.info("Restoring {} persisted overlay(s)", configured.size)
        for (overlay in configured) {
            overlayLoadScope.launch { restoreOne(overlay) }
        }
    }

    private suspend fun restoreOne(overlay: GifOverlayConfig) {
        val cachedResult = OverlayDownloader.download(overlay.url)
        val cached = cachedResult.getOrElse { error ->
            warnRestoreFailure("download", overlay, error)
            return
        }
        val decodedResult = OverlayDecoder.decode(cached.path, cached.contentType)
        val decoded = decodedResult.getOrElse { error ->
            warnRestoreFailure("decode", overlay, error)
            return
        }
        try {
            ImageTextureManager.upload(overlay.id, decoded.toImageFrames()).join()
            DyeTrackerMod.debug("Restored overlay '{}' ({} frames)", overlay.id, decoded.frames.size)
        } catch (e: CancellationException) {
            // Client is stopping — propagate so the scope can shut down cleanly.
            throw e
        } catch (e: Throwable) {
            warnRestoreFailure("upload", overlay, e)
        }
    }

    private fun warnRestoreFailure(stage: String, overlay: GifOverlayConfig, error: Throwable) {
        DyeTrackerMod.warn(
            "Could not restore overlay '{}' ({}) from {}: {}",
            overlay.id, stage, overlay.url, error.message ?: error.javaClass.simpleName
        )
    }
}
