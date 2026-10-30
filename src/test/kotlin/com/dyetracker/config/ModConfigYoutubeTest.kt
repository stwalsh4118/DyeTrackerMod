package com.dyetracker.config

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pure-JVM tests for the PBI 83 `youtubeEnabled` flag, `youtubeRelayUrl` override and
 * `youtubeLastLink`: they default to off and blank, config files that predate them load that way,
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
    }

    @Test
    fun `config files predating the fields load with YouTube off and no relay override`() {
        val legacy = """{ "apiUrl": "https://example.test", "authToken": "", "discordEnabled": true }"""
        val config = json.decodeFromString<ModConfig>(legacy)
        assertFalse(config.youtubeEnabled, "missing flag defaults to off, leaving existing configs unchanged")
        assertEquals("", config.youtubeRelayUrl, "missing override defaults to blank")
        assertEquals("", config.youtubeLastLink, "missing last link defaults to blank")
    }

    @Test
    fun `YouTube fields round-trip through JSON so they survive a restart`() {
        val saved = json.encodeToString(
            ModConfig(
                youtubeEnabled = true,
                youtubeRelayUrl = "http://localhost:8788/embed/youtube.html",
                youtubeLastLink = LAST_LINK,
            ),
        )
        assertTrue(saved.contains("youtubeEnabled"), "flag is written to disk")
        assertTrue(saved.contains("youtubeRelayUrl"), "override is written to disk")
        assertTrue(saved.contains("youtubeLastLink"), "last link is written to disk")

        val reloaded = json.decodeFromString<ModConfig>(saved)
        assertTrue(reloaded.youtubeEnabled, "enabled state persists across a save/load cycle")
        assertEquals("http://localhost:8788/embed/youtube.html", reloaded.youtubeRelayUrl)
        assertEquals(LAST_LINK, reloaded.youtubeLastLink, "last link persists across a save/load cycle")
    }

    private companion object {
        const val LAST_LINK = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"
    }
}
