package com.dyetracker.config

import com.dyetracker.DyeTrackerMod
import com.dyetracker.data.DyeRotation
import com.dyetracker.dyeprogress.DyeProgressWidgetConfig
import com.dyetracker.overlay.GifOverlayConfig
import com.dyetracker.rotation.RotationWidgetConfig
import com.dyetracker.session.SessionWidgetConfig
import com.dyetracker.spotify.SpotifyWidgetConfig
import com.dyetracker.ui.persist.PlacementStore
import com.dyetracker.ui.theme.ThemePresets
import com.dyetracker.ui.theme.ThemeState
import com.dyetracker.ui.theme.clampHudAlpha
import com.dyetracker.ui.theme.resetCustom
import com.dyetracker.ui.theme.startCustomEdit
import com.dyetracker.ui.theme.validOverrides
import com.dyetracker.youtube.YoutubeConstants
import com.dyetracker.youtube.YoutubeWidgetConfig
import com.dyetracker.youtube.relayBase
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files
import java.nio.file.Path

/**
 * Manages loading, saving, and accessing the mod configuration.
 *
 * Configuration is stored in the game's config directory under
 * `config/dyetracker/config.json`.
 */
object ConfigManager {
    private const val CONFIG_DIR_NAME = "dyetracker"
    private const val CONFIG_FILE_NAME = "config.json"

    private val gifsLock = Any()
    private val rotationLock = Any()
    private val dyeProgressLock = Any()
    private val spotifyLock = Any()
    private val youtubeLock = Any()
    private val sessionLock = Any()

    /**
     * Persisted placement store for the GIF/image HUD overlays. Provides the generic
     * add/remove/update/updateTransient/flush API over the `gifs` config slice; the GIF
     * subsystem mutates overlays exclusively through this. Other features create their own
     * [PlacementStore] over their own config slice the same way.
     */
    val gifPlacements: PlacementStore<GifOverlayConfig> = PlacementStore(
        read = { config.gifs },
        write = { slice -> replaceConfig { it.copy(gifs = slice) } },
        persist = { save() },
        lock = gifsLock,
    )

    /**
     * Placement store for the singleton dye-rotation widget. Bridges the single nullable
     * [ModConfig.rotationWidget] field to the list-based [PlacementStore] (0-or-1 elements) so the
     * rotation widget reuses the same transient-update-then-flush machinery as the GIF overlays.
     */
    val rotationPlacements: PlacementStore<RotationWidgetConfig> = PlacementStore(
        read = { config.rotationWidget?.let { listOf(it) } ?: emptyList() },
        write = { slice -> replaceConfig { it.copy(rotationWidget = slice.firstOrNull()) } },
        persist = { save() },
        lock = rotationLock,
    )

    /**
     * Placement store for the multi-instance single-dye progress widgets (PBI 34). Mirrors
     * [gifPlacements] over the `dyeProgressWidgets` config slice; the dye-progress subsystem
     * adds/removes/edits widgets exclusively through this.
     */
    val dyeProgressPlacements: PlacementStore<DyeProgressWidgetConfig> = PlacementStore(
        read = { config.dyeProgressWidgets },
        write = { slice -> replaceConfig { it.copy(dyeProgressWidgets = slice) } },
        persist = { save() },
        lock = dyeProgressLock,
    )

    /**
     * Placement store for the singleton Spotify now-playing widget (PBI 76). Bridges the single
     * nullable [ModConfig.spotifyWidget] field to the list-based [PlacementStore] (0-or-1
     * elements), exactly like [rotationPlacements].
     */
    val spotifyPlacements: PlacementStore<SpotifyWidgetConfig> = PlacementStore(
        read = { config.spotifyWidget?.let { listOf(it) } ?: emptyList() },
        write = { slice -> replaceConfig { it.copy(spotifyWidget = slice.firstOrNull()) } },
        persist = { save() },
        lock = spotifyLock,
    )

    /**
     * Placement store for the singleton YouTube HUD panel (PBI 83). Bridges the single nullable
     * [ModConfig.youtubeWidget] field to the list-based [PlacementStore] (0-or-1 elements), exactly
     * like [spotifyPlacements].
     */
    val youtubePlacements: PlacementStore<YoutubeWidgetConfig> = PlacementStore(
        read = { config.youtubeWidget?.let { listOf(it) } ?: emptyList() },
        write = { slice -> replaceConfig { it.copy(youtubeWidget = slice.firstOrNull()) } },
        persist = { save() },
        lock = youtubeLock,
    )

    /** The YouTube HUD panel's placement (PBI 83), or the default one before it has been seeded. */
    fun youtubePlacement(): YoutubeWidgetConfig = youtubePlacements.all().firstOrNull() ?: YoutubeWidgetConfig()

    /**
     * Placement store for the singleton session HUD widget (PBI 89). Bridges the single nullable
     * [ModConfig.sessionWidget] field to the list-based [PlacementStore] (0-or-1 elements), exactly
     * like [rotationPlacements].
     */
    val sessionPlacements: PlacementStore<SessionWidgetConfig> = PlacementStore(
        read = { config.sessionWidget?.let { listOf(it) } ?: emptyList() },
        write = { slice -> replaceConfig { it.copy(sessionWidget = slice.firstOrNull()) } },
        persist = { save() },
        lock = sessionLock,
    )

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * The current configuration. Defaults to default values until [load] is called.
     */
    var config: ModConfig = ModConfig()
        private set

    /**
     * The path to the configuration file.
     */
    val configPath: Path by lazy {
        FabricLoader.getInstance().configDir
            .resolve(CONFIG_DIR_NAME)
            .resolve(CONFIG_FILE_NAME)
    }

    /**
     * The path to the configuration directory.
     */
    private val configDir: Path by lazy {
        FabricLoader.getInstance().configDir.resolve(CONFIG_DIR_NAME)
    }

    /** Swaps the config in memory only; a placement store saves it separately. */
    @Synchronized
    private fun replaceConfig(updater: (ModConfig) -> ModConfig) {
        config = updater(config)
    }

    /**
     * Loads the configuration from disk.
     *
     * If the configuration file doesn't exist, creates it with default values.
     * If the file is corrupted or unreadable, logs a warning and uses defaults.
     */
    @Synchronized
    fun load() {
        try {
            DyeTrackerMod.info("Config path: {}", configPath.toAbsolutePath())
            ensureConfigDirExists()

            if (Files.exists(configPath)) {
                DyeTrackerMod.info("Loading existing config from {}", configPath.toAbsolutePath())
                val content = Files.readString(configPath)
                config = try {
                    json.decodeFromString<ModConfig>(content)
                } catch (e: Exception) {
                    DyeTrackerMod.warn("Failed to parse config file, using defaults: {}", e.message)
                    ModConfig()
                }
                ThemeState.apply(config)
                DyeTrackerMod.info("Config loaded: apiUrl={}", config.apiUrl)
            } else {
                DyeTrackerMod.info("Config file not found, creating default at {}", configPath.toAbsolutePath())
                config = ModConfig()
                ThemeState.apply(config)
                save()
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("Failed to load configuration", e)
            config = ModConfig()
            ThemeState.apply(config)
        }
    }

    /**
     * Saves the current configuration to disk.
     */
    @Synchronized
    fun save() {
        try {
            ensureConfigDirExists()
            val content = json.encodeToString(config)
            Files.writeString(configPath, content)
            DyeTrackerMod.info("Configuration saved to {}", configPath.toAbsolutePath())
        } catch (e: Exception) {
            DyeTrackerMod.error("Failed to save configuration", e)
        }
    }

    /**
     * Updates the configuration with new values and saves to disk. Every write to the
     * config is synchronized: settings change on the client thread while logins are saved on background ones.
     *
     * @param updater A function that receives the current config and returns the updated config.
     */
    @Synchronized
    fun update(updater: (ModConfig) -> ModConfig) {
        config = updater(config)
        ThemeState.apply(config)
        save()
    }

    /**
     * Get the last-known captured dye rotation, or null if none has been captured yet.
     */
    fun getDyeRotation(): DyeRotation? = config.dyeRotation

    /**
     * Persist a newly captured dye rotation, replacing any prior one (last-write-wins). Writes
     * through the standard [update] path so it is saved to disk immediately.
     */
    fun updateDyeRotation(rotation: DyeRotation) {
        update { it.copy(dyeRotation = rotation) }
    }

    /**
     * Whether DVD-bounce mode is enabled (PBI 38). The persisted on/off flag; drift positions are
     * never stored.
     */
    fun isBounceEnabled(): Boolean = config.bounceEnabled

    /**
     * Persist the bounce-mode on/off flag, flushing to disk immediately via the standard [update]
     * path. Only this boolean is written; no drift/velocity state is ever serialized.
     */
    fun setBounceEnabled(enabled: Boolean) {
        update { it.copy(bounceEnabled = enabled) }
    }

    /** Whether a new rotation is revealed with the case-opening animation (PBI 95). */
    fun isRotationRevealEnabled(): Boolean = config.rotationRevealEnabled

    /** Persist the rotation reveal on/off flag, flushing to disk immediately via [update]. */
    fun setRotationRevealEnabled(enabled: Boolean) {
        update { it.copy(rotationRevealEnabled = enabled) }
    }

    /** The dyes the player wants, which land bigger in the rotation reveal (PBI 95). */
    fun wantedDyes(): Set<String> = config.wantedDyes

    /** Add [dyeId] to the wanted dyes, or take it off when it is one, and persist it; returns whether it is wanted now. */
    fun toggleWantedDye(dyeId: String): Boolean {
        update { it.copy(wantedDyes = if (dyeId in it.wantedDyes) it.wantedDyes - dyeId else it.wantedDyes + dyeId) }
        return dyeId in config.wantedDyes
    }

    /** Want no dyes, and persist it. */
    fun clearWantedDyes() {
        update { it.copy(wantedDyes = emptySet()) }
    }

    /**
     * Whether Discord Rich Presence is on (PBI 77). Read by the presence worker each tick.
     */
    fun isDiscordEnabled(): Boolean = config.discordEnabled

    /**
     * Persist the Discord Rich Presence on/off flag, flushing to disk immediately via the standard
     * [update] path. The presence worker picks it up on its next tick.
     */
    fun setDiscordEnabled(enabled: Boolean) {
        update { it.copy(discordEnabled = enabled) }
    }

    /**
     * Whether the in-game YouTube player is on (PBI 83).
     */
    fun isYoutubeEnabled(): Boolean = config.youtubeEnabled

    /**
     * Persist the YouTube player on/off flag, flushing to disk immediately via the standard
     * [update] path.
     */
    fun setYoutubeEnabled(enabled: Boolean) {
        update { it.copy(youtubeEnabled = enabled) }
    }

    /**
     * The YouTube relay page to load (PBI 83): the hand-edited `youtubeRelayUrl` override when set,
     * else the production relay.
     */
    fun youtubeRelayBase(): String = relayBase(config.youtubeRelayUrl)

    /**
     * The raw link text last played successfully (PBI 83), blank when none.
     */
    fun youtubeLastLink(): String = config.youtubeLastLink

    /**
     * Persist the last link played, flushing to disk immediately via the standard [update] path.
     */
    fun setYoutubeLastLink(link: String) {
        update { it.copy(youtubeLastLink = link) }
    }

    /**
     * The YouTube player's own volume, 0–100 (PBI 83), before the master volume scales it.
     */
    fun youtubeVolume(): Int = config.youtubeVolume

    /**
     * Persist the YouTube player's volume, clamped to 0–100, flushing to disk immediately via the
     * standard [update] path.
     */
    fun setYoutubeVolume(percent: Int) {
        val clamped = percent.coerceIn(YoutubeConstants.VOLUME_MIN, YoutubeConstants.VOLUME_MAX)
        update { it.copy(youtubeVolume = clamped) }
    }

    /**
     * True when the downloaded Chromium is to be deleted at the next start (PBI 83).
     */
    fun isYoutubeRemovePending(): Boolean = config.youtubeRemovePending

    /**
     * Persist whether the next start deletes the downloaded Chromium, flushing to disk immediately
     * via the standard [update] path.
     */
    fun setYoutubeRemovePending(pending: Boolean) {
        update { it.copy(youtubeRemovePending = pending) }
    }

    /**
     * The dye the Discord card shows as the hunt (PBI 77), blank for none. Read by the presence
     * worker each tick.
     */
    fun discordHuntDyeId(): String = config.discordHuntDyeId

    /**
     * Persist the Discord hunt dye (blank clears it), flushing to disk immediately via the standard
     * [update] path. The presence worker picks it up on its next tick.
     */
    fun setDiscordHuntDyeId(dyeId: String) {
        update { it.copy(discordHuntDyeId = dyeId) }
    }

    /**
     * Whether "Tint all widgets" is on (PBI 76): the rotation and dye-progress widgets take the
     * playing Spotify track's album colors.
     */
    fun isSpotifyTintAll(): Boolean = config.spotifyTintAll

    /** Persist the "Tint all widgets" flag, flushing to disk immediately via the standard [update] path. */
    fun setSpotifyTintAll(enabled: Boolean) {
        update { it.copy(spotifyTintAll = enabled) }
    }

    /** The active theme key (PBI 81): a [ThemePresets] key, or any other string, which resolves to Default. */
    fun themeKey(): String = config.themeKey

    /**
     * Persist the theme key, flushing to disk immediately via the standard [update] path, which also
     * makes it the active theme for the next frame.
     */
    fun setThemeKey(key: String) {
        update { it.copy(themeKey = key) }
    }

    /**
     * Set the Custom slot's override [overrideKey] (a `ThemeOverrides.KEYS` key) to [rgb] via
     * [startCustomEdit] and the standard [update] path, so Custom is active from the next frame.
     */
    fun editCustomColor(overrideKey: String, rgb: Int) = update { startCustomEdit(it, overrideKey, rgb) }

    /** Clear the Custom slot's overrides and switch to its base theme ([resetCustom]), via the standard [update] path. */
    fun resetCustomTheme() = update { resetCustom(it) }

    /** Whether there is a Custom slot (PBI 81): at least one valid override ([validOverrides]). */
    fun hasCustomTheme(): Boolean = validOverrides(config).isNotEmpty()

    /** The saved background alpha of the HUD widget panels (PBI 81), `0..255` once applied. */
    fun hudPanelAlpha(): Int = config.hudPanelAlpha

    /**
     * Persist the HUD panel alpha ([clampHudAlpha]), flushing to disk immediately via the standard
     * [update] path, which also makes it the live alpha. Touches no theme field.
     */
    fun setHudPanelAlpha(alpha: Int) = update { it.copy(hudPanelAlpha = clampHudAlpha(alpha)) }

    /**
     * Resets the configuration to default values and saves to disk.
     */
    @Synchronized
    fun reset() {
        config = ModConfig()
        ThemeState.apply(config)
        save()
        DyeTrackerMod.info("Configuration reset to defaults")
    }

    private fun ensureConfigDirExists() {
        if (!Files.exists(configDir)) {
            Files.createDirectories(configDir)
        }
    }
}
