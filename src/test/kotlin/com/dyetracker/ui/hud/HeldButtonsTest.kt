package com.dyetracker.ui.hud

import com.mojang.blaze3d.platform.InputConstants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [HeldButtons] (task 83-10 fix round 1): a region press lasts until every button pressed during it
 * is released, in any order, so the browser gets each release and never keeps a button held.
 */
class HeldButtonsTest {

    private val left = InputConstants.MOUSE_BUTTON_LEFT
    private val right = InputConstants.MOUSE_BUTTON_RIGHT

    @Test
    fun `nothing is held at first`() {
        val held = HeldButtons<String>()
        assertTrue(held.isEmpty())
        assertEquals(emptyList(), held.releaseAll())
    }

    @Test
    fun `the first press starts the hold and a second does not`() {
        val held = HeldButtons<String>()
        assertTrue(held.press(left, "left"))
        assertFalse(held.press(right, "right"))
        assertFalse(held.isEmpty())
    }

    @Test
    fun `the held button's release ends a one-button hold`() {
        val held = HeldButtons<String>()
        held.press(left, "left")
        assertTrue(held.release(left))
        assertTrue(held.isEmpty())
    }

    @Test
    fun `releasing the second button keeps the first held`() {
        val held = HeldButtons<String>()
        held.press(left, "left")
        held.press(right, "right")
        assertTrue(held.release(right))
        assertFalse(held.isEmpty())
        assertTrue(held.release(left))
        assertTrue(held.isEmpty())
    }

    @Test
    fun `releasing the first button keeps the second held, so its release still belongs to the hold`() {
        val held = HeldButtons<String>()
        held.press(left, "left")
        held.press(right, "right")
        assertTrue(held.release(left))
        assertFalse(held.isEmpty())
        assertTrue(held.release(right))
        assertTrue(held.isEmpty())
    }

    @Test
    fun `a release of a button that is not held does not belong to the hold`() {
        val held = HeldButtons<String>()
        held.press(left, "left")
        assertFalse(held.release(right))
        assertFalse(held.isEmpty())
    }

    @Test
    fun `a release with nothing held does not belong to a hold`() {
        assertFalse(HeldButtons<String>().release(left))
    }

    @Test
    fun `releasing all gives every press, oldest first, and ends the hold`() {
        val held = HeldButtons<String>()
        held.press(left, "left")
        held.press(right, "right")
        assertEquals(listOf("left", "right"), held.releaseAll())
        assertTrue(held.isEmpty())
    }

    @Test
    fun `a button pressed again while held keeps its first press`() {
        val held = HeldButtons<String>()
        held.press(left, "first")
        assertFalse(held.press(left, "second"))
        assertEquals(listOf("first"), held.releaseAll())
    }
}
