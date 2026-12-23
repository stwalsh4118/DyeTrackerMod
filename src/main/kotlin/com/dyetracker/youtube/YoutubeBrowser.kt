package com.dyetracker.youtube

import com.dyetracker.DyeTrackerMod
import com.dyetracker.config.ConfigManager
import com.mojang.blaze3d.platform.cursor.CursorType
import net.dimaskama.mcef.api.MCEFApi
import net.dimaskama.mcef.api.MCEFBrowser
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import java.nio.file.Path

/**
 * The load to apply once Chromium is ready: [pendingUrl], unless YouTube was turned off while it
 * waited ([enabled] false), so a video never starts with the feature off.
 */
internal fun pendingLoadToApply(enabled: Boolean, pendingUrl: String?): String? = pendingUrl?.takeIf { enabled }

/** The relay page's script API (83-1). */
private const val RELAY_API = "window.dyetracker"

/** Script that makes the relay page's API [call], such as `pause()`; a no-op on a page without the API. */
internal fun relayJs(call: String): String = "$RELAY_API&&$RELAY_API.$call"

/**
 * Owns the one MCEF Modern (Chromium) browser that plays YouTube (PBI 83). Nothing here touches
 * MCEF until [startInitialization] is called. Every call runs on the client thread; the only work
 * off it is MCEF's own start-up, whose completion is handed back with [Minecraft.execute].
 *
 * The browser is created by the first [load] once MCEF is ready; a [load] before then is remembered
 * and applied when it becomes ready. Input coordinates are browser pixels from its top-left.
 *
 * MCEF starts once per process: when its start-up fails, YouTube turns off and stays [failed] for
 * the rest of the session.
 */
object YoutubeBrowser {

    private const val HEADLESS_PROPERTY = "java.awt.headless"
    private const val HEADLESS_OFF = "false"

    /** MCEF's percentage when it isn't known. */
    private const val UNKNOWN_PERCENT = -1f

    /** Browser size before any [resize]: MCEF needs a size right after creation. */
    private const val DEFAULT_WIDTH_PX = 1280
    private const val DEFAULT_HEIGHT_PX = 720

    private var initialization: MCEFApi.Initialization? = null
    private var failed = false
    private var browser: MCEFBrowser? = null
    private var pendingUrl: String? = null
    private var loadIssued = false
    private var widthPx = DEFAULT_WIDTH_PX
    private var heightPx = DEFAULT_HEIGHT_PX

    /**
     * Start MCEF's Chromium download and start-up, or return the one already started (or failed:
     * MCEF never retries). jcef's off-screen rendering uses AWT events, and MCEF's pre-launch hook
     * that turns AWT headless mode off is not registered in its published jars, so this does it
     * just before the first start.
     */
    fun startInitialization(): MCEFApi.Initialization {
        initialization?.let { return it }
        if (System.getProperty(HEADLESS_PROPERTY) != HEADLESS_OFF) {
            System.setProperty(HEADLESS_PROPERTY, HEADLESS_OFF)
        }
        val started = MCEFApi.initialize()
        initialization = started
        started.future.whenComplete { _, error ->
            Minecraft.getInstance().execute { if (error == null) applyPendingLoad() else onFailed(error) }
        }
        return started
    }

    /** The start-up begun by [startInitialization], or null when it hasn't been called. */
    fun initialization(): MCEFApi.Initialization? = initialization

    /** True once [startInitialization] has been called this session. */
    fun initializationStarted(): Boolean = initialization != null

    /** True once MCEF's start-up has failed this session; it stays failed until Minecraft restarts. */
    fun failed(): Boolean = failed

    /** MCEF's folder: `mcef-modern` in the Fabric config folder. */
    fun mcefDir(): Path = FabricLoader.getInstance().configDir.resolve(YoutubeConstants.MCEF_DIR_NAME)

    /** True when Chromium has been downloaded and installed ([YoutubeConstants.INSTALL_MARKER] exists). */
    fun chromiumInstalled(): Boolean = chromiumInstalledIn(mcefDir())

    /**
     * True when [startInitialization] won't download Chromium ([YoutubeSetupState.chromiumAvailable]).
     * Every start but the confirm dialog's "yes" checks this first.
     */
    fun chromiumAvailable(): Boolean = YoutubeSetupState.chromiumAvailable(chromiumInstalled(), initializationStarted())

    /**
     * Where Chromium's setup stands now ([YoutubeSetupState.view]). A start-up whose future failed
     * counts as failed at once, before [failed] is set on the client thread.
     */
    fun setupView(): SetupView {
        val started = initialization
        val failedNow = failed || started?.future?.isCompletedExceptionally == true
        return YoutubeSetupState.view(
            installed = chromiumInstalled(),
            stage = started?.stage?.let(::setupStage),
            percent = started?.percentage ?: UNKNOWN_PERCENT,
            failed = failedNow,
        )
    }

    /**
     * True once MCEF has started successfully. MCEF also reports the DONE stage when start-up
     * fails, so this reads the future, not the stage.
     */
    fun isReady(): Boolean {
        val future = initialization?.future ?: return false
        return future.isDone && !future.isCompletedExceptionally
    }

    /**
     * Load [url]: creates the browser on the first call once MCEF is ready, else navigates the
     * existing one. Before MCEF is ready the URL is remembered and loaded when it is.
     */
    fun load(url: String) {
        loadIssued = true
        if (!isReady()) {
            pendingUrl = url
            return
        }
        val current = browser
        if (current == null) {
            val created = MCEFApi.getInstance().createBrowser(url, false)
            created.resize(widthPx, heightPx)
            browser = created
        } else {
            current.cefBrowser.loadURL(url)
        }
    }

    /** True once [load] has been called this client session, even if that load still waits for Chromium. */
    fun wasLoaded(): Boolean = loadIssued

    /** Size the browser to [widthPx] x [heightPx] real pixels; a no-op when unchanged. */
    fun resize(widthPx: Int, heightPx: Int) {
        if (widthPx == this.widthPx && heightPx == this.heightPx) return
        this.widthPx = widthPx
        this.heightPx = heightPx
        browser?.resize(widthPx, heightPx)
    }

    /** The browser's current frame, or null when there is no browser or no frame yet. */
    fun textureView() = browser?.textureView

    /** The cursor the browser asks for, or the default cursor when there is no browser. */
    fun cursorType(): CursorType = browser?.cursorType ?: CursorType.DEFAULT

    /** Run [js] in the loaded page; dropped when there is no browser. */
    fun runJs(js: String) {
        val cef = browser?.cefBrowser ?: return
        cef.executeJavaScript(js, cef.url, 0)
    }

    /** Give the browser keyboard focus, or take it away. */
    fun setFocus(focused: Boolean) {
        browser?.setFocus(focused)
    }

    /** A mouse press at browser pixel ([x], [y]). */
    fun forwardMouseClicked(x: Int, y: Int, event: MouseButtonEvent, doubled: Boolean) {
        browser?.onMouseClicked(atBrowserPx(x, y, event), doubled)
    }

    /** A mouse release at browser pixel ([x], [y]). */
    fun forwardMouseReleased(x: Int, y: Int, event: MouseButtonEvent) {
        browser?.onMouseReleased(atBrowserPx(x, y, event))
    }

    /** A wheel turn of [amount] at browser pixel ([x], [y]). */
    fun forwardMouseScrolled(x: Int, y: Int, amount: Double) {
        browser?.onMouseScrolled(x, y, amount)
    }

    /** The mouse moved to browser pixel ([x], [y]). */
    fun forwardMouseMoved(x: Int, y: Int) {
        browser?.onMouseMoved(x, y)
    }

    /** A key press. */
    fun forwardKeyPressed(event: KeyEvent) {
        browser?.onKeyPressed(event)
    }

    /** A key release. */
    fun forwardKeyReleased(event: KeyEvent) {
        browser?.onKeyReleased(event)
    }

    /** A typed character. */
    fun forwardCharTyped(event: CharacterEvent) {
        browser?.onCharTyped(event)
    }

    /** Forget a load waiting for Chromium to be ready, so it never applies. */
    fun cancelPendingLoad() {
        pendingUrl = null
    }

    /** Close the browser, at client stop. MCEF disposes its Chromium app itself. */
    fun close() {
        val current = browser ?: return
        browser = null
        pendingUrl = null
        try {
            current.close()
        } catch (e: RuntimeException) {
            DyeTrackerMod.warn("Could not close the YouTube browser: {}", e.message ?: e.javaClass.simpleName)
        }
    }

    /** Start-up failed with [error]: turn YouTube off for the session, keeping the cause in the log. */
    private fun onFailed(error: Throwable) {
        failed = true
        pendingUrl = null
        ConfigManager.setYoutubeEnabled(false)
        DyeTrackerMod.error("YouTube: Chromium failed to start", error)
    }

    private fun applyPendingLoad() {
        val url = pendingLoadToApply(ConfigManager.isYoutubeEnabled(), pendingUrl)
        pendingUrl = null
        if (url != null) load(url)
    }

    /** [event] moved to browser pixel ([x], [y]): MCEF reads the position from the event. */
    private fun atBrowserPx(x: Int, y: Int, event: MouseButtonEvent): MouseButtonEvent =
        MouseButtonEvent(x.toDouble(), y.toDouble(), event.buttonInfo())

    /** MCEF's [stage] as a [SetupStage]. */
    private fun setupStage(stage: MCEFApi.Initialization.Stage): SetupStage = when (stage) {
        MCEFApi.Initialization.Stage.NOT_STARTED -> SetupStage.NOT_STARTED
        MCEFApi.Initialization.Stage.DOWNLOADING -> SetupStage.DOWNLOADING
        MCEFApi.Initialization.Stage.EXTRACTING -> SetupStage.EXTRACTING
        MCEFApi.Initialization.Stage.INSTALL -> SetupStage.INSTALL
        MCEFApi.Initialization.Stage.INITIALIZING -> SetupStage.INITIALIZING
        MCEFApi.Initialization.Stage.DONE -> SetupStage.DONE
    }
}
