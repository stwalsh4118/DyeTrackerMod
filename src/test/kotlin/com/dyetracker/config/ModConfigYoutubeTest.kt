package com.dyetracker.config

import com.dyetracker.youtube.YoutubeConstants
import com.dyetracker.youtube.YoutubeWidgetConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pure-JVM tests for the PBI 83 `youtubeEnabled` flag, `youtubeRelayUrl` override,
 * `youtubeLastLink`, `youtubeVolume`, `youtubeWidget` placement and `youtubeRemovePending` flag: they
 * default to off, blank, 50, null and false, config files
 * that predate them load that way,
 * and they round-trip through JSON so the choice survives a restart. Mirrors [ConfigManager]'s JSON settings; no Minecraft runtime.
 */
class ModConfigYoutubeTest {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `default config has YouTube off and no relay override`() {
        val config = ModConfig()
        assertFalse(config.youtubeEnabled, "YouTube is off by default")
        assertEquals("", config.youtubeRelayUrl, "no relay override by default")
        assertEquals("", config.youtubeLastLink, "no last link by default")
        assertEquals(50, config.youtubeVolume, "volume is 50 by default")
        assertNull(config.youtubeWidget, "no panel placement until the feature seeds one")
        assertFalse(config.youtubeRemovePending, "no Chromium removal pending by default")
    }

    @Test
    fun `config files predating the fields load with YouTube off and no relay override`() {
        val legacy = """{ "apiUrl": "https://example.test", "authToken": "", "discordEnabled": true }"""
        val config = json.decodeFromString<ModConfig>(legacy)
        assertFalse(config.youtubeEnabled, "missing flag defaults to off, leaving existing configs unchanged")
        assertEquals("", config.youtubeRelayUrl, "missing override defaults to blank")
        assertEquals("", config.youtubeLastLink, "missing last link defaults to blank")
        assertEquals(50, config.youtubeVolume, "missing volume defaults to 50")
        assertNull(config.youtubeWidget, "missing placement defaults to null")
        assertFalse(config.youtubeRemovePending, "missing removal flag defaults to false")
    }

    @Test
    fun `YouTube fields round-trip through JSON so they survive a restart`() {
        val saved = json.encodeToString(
            ModConfig(
                youtubeEnabled = true,
                youtubeRelayUrl = "http://localhost:8788/embed/youtube.html",
                youtubeLastLink = LAST_LINK,
                youtubeVolume = SAVED_VOLUME,
                youtubeRemovePending = true,
            ),
        )
        assertTrue(saved.contains("youtubeEnabled"), "flag is written to disk")
        assertTrue(saved.contains("youtubeRelayUrl"), "override is written to disk")
        assertTrue(saved.contains("youtubeLastLink"), "last link is written to disk")
        assertTrue(saved.contains("youtubeVolume"), "volume is written to disk")
        assertTrue(saved.contains("youtubeRemovePending"), "removal flag is written to disk")

        val reloaded = json.decodeFromString<ModConfig>(saved)
        assertTrue(reloaded.youtubeEnabled, "enabled state persists across a save/load cycle")
        assertEquals("http://localhost:8788/embed/youtube.html", reloaded.youtubeRelayUrl)
        assertEquals(LAST_LINK, reloaded.youtubeLastLink, "last link persists across a save/load cycle")
        assertEquals(SAVED_VOLUME, reloaded.youtubeVolume, "volume persists across a save/load cycle")
        assertTrue(reloaded.youtubeRemovePending, "a pending removal survives a restart")
    }

    @Test
    fun `the panel placement round-trips through JSON so it survives a restart`() {
        val placement = YoutubeWidgetConfig(x = 0.4f, y = 0.6f, scale = 1.5f, visible = false)
        val saved = json.encodeToString(ModConfig(youtubeWidget = placement))
        assertTrue(saved.contains("youtubeWidget"), "placement is written to disk")

        val reloaded = json.decodeFromString<ModConfig>(saved)
        assertEquals(placement, reloaded.youtubeWidget, "placement persists across a save/load cycle")
        assertEquals(YoutubeConstants.WIDGET_ID, reloaded.youtubeWidget?.id)
    }

    @Test
    fun `a default panel placement sits at the top left at scale 1`() {
        val placement = YoutubeWidgetConfig()
        assertEquals(YoutubeConstants.WIDGET_ID, placement.id)
        assertEquals(0.2f, placement.x)
        assertEquals(0.25f, placement.y)
        assertEquals(1.0f, placement.scale)
        assertTrue(placement.visible)
    }

    private companion object {
        const val SAVED_VOLUME = 20
        const val LAST_LINK = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"
    }
}
