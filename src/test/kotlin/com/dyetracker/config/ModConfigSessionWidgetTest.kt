package com.dyetracker.config

import com.dyetracker.session.SESSION_WIDGET_ID
import com.dyetracker.session.SessionWidgetConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Pure-JVM serialization tests for the PBI 89 `sessionWidget` placement: config files that predate
 * it load with no placement (back-compat), a placement round-trips through JSON so it survives a
 * restart, and the default is the visible singleton at the left, in the upper third. Mirrors
 * [ConfigManager]'s JSON settings; no Minecraft runtime.
 */
class ModConfigSessionWidgetTest {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `config files predating the session widget load with no placement`() {
        val legacy = """{ "apiUrl": "https://example.test", "authToken": "", "bounceEnabled": true }"""
        assertNull(json.decodeFromString<ModConfig>(legacy).sessionWidget, "missing field defaults to null")
    }

    @Test
    fun `a session widget placement round-trips through JSON`() {
        val placement = SessionWidgetConfig(x = 0.25f, y = 0.75f, scale = 1.5f, visible = false)
        val reloaded = json.decodeFromString<ModConfig>(json.encodeToString(ModConfig(sessionWidget = placement)))
        assertEquals(placement, reloaded.sessionWidget)
    }

    @Test
    fun `the default placement is the visible singleton at the left in the upper third`() {
        assertEquals(
            SessionWidgetConfig(id = SESSION_WIDGET_ID, x = 0.15f, y = 0.55f, scale = 1.0f, visible = true),
            SessionWidgetConfig(),
        )
        assertEquals("session", SESSION_WIDGET_ID)
    }
}
