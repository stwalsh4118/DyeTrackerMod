package com.dyetracker.youtube

import com.dyetracker.DyeTrackerMod
import com.dyetracker.config.ConfigManager
import com.mojang.blaze3d.platform.cursor.CursorType
import net.dimaskama.mcef.api.MCEFApi
import net.dimaskama.mcef.api.MCEFBrowser
import net.minecraft.client.Minecraft
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent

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
 */
object YoutubeBrowser {

    private const val HEADLESS_PROPERTY = "java.awt.headless"
    private const val HEADLESS_OFF = "false"

    /** Browser size before any [resize]: MCEF needs a size right after creation. */
    private const val DEFAULT_WIDTH_PX = 1280
    private const val DEFAULT_HEIGHT_PX = 720

    private var initialization: MCEFApi.Initialization? = null
    private var browser: MCEFBrowser? = null
    private var pendingUrl: String? = null
    private var loadIssued = false
    private var widthPx = DEFAULT_WIDTH_PX
    private var heightPx = DEFAULT_HEIGHT_PX

    /**
     * Start MCEF's Chromium download and start-up, or return the one already started. jcef's
     * off-screen rendering uses AWT events, and MCEF's pre-launch hook that turns AWT headless mode
     * off is not registered in its published jars, so this does it just before the first start.
     */
    fun startInitialization(): MCEFApi.Initialization {
        initialization?.let { return it }
        if (System.getProperty(HEADLESS_PROPERTY) != HEADLESS_OFF) {
            System.setProperty(HEADLESS_PROPERTY, HEADLESS_OFF)
        }
        val started = MCEFApi.initialize()
        initialization = started
        started.future.thenRun { Minecraft.getInstance().execute(::applyPendingLoad) }
        return started
    }

    /** The start-up begun by [startInitialization], or null when it hasn't been called. */
    fun initialization(): MCEFApi.Initialization? = initialization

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

    private fun applyPendingLoad() {
        val url = pendingLoadToApply(ConfigManager.isYoutubeEnabled(), pendingUrl)
        pendingUrl = null
        if (url != null) load(url)
    }

    /** [event] moved to browser pixel ([x], [y]): MCEF reads the position from the event. */
    private fun atBrowserPx(x: Int, y: Int, event: MouseButtonEvent): MouseButtonEvent =
        MouseButtonEvent(x.toDouble(), y.toDouble(), event.buttonInfo())
}
