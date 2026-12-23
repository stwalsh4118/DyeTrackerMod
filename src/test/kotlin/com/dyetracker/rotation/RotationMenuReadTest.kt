package com.dyetracker.rotation

import com.dyetracker.data.DyeRotation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Unit coverage for when Vincent's menu counts as filled (PBI 95). */
class RotationMenuReadTest {

    private val empty = DyeRotation()
    private val one = DyeRotation(listOf("jade"), boosts = mapOf("jade" to 2), skyblockYear = 468)
    private val full = DyeRotation(listOf("jade", "iceberg", "midnight"), boosts = mapOf("jade" to 2, "midnight" to 3), skyblockYear = 468)

    private fun RotationMenuRead.waits(rotation: DyeRotation, ticks: Int) =
        repeat(ticks) { assertNull(observe(rotation), "tick ${it + 1}") }

    @Test
    fun `a menu that is filled at once is read on the fifth tick`() {
        val read = RotationMenuRead()
        read.waits(full, 4)
        assertFalse(read.done)
        assertEquals(full, read.observe(full))
        assertTrue(read.done)
    }

    @Test
    fun `a new capture time each tick doesn't hold up the read`() {
        val read = RotationMenuRead()
        repeat(4) { assertNull(read.observe(full.copy(capturedAt = it.toLong()))) }
        assertEquals(full.copy(capturedAt = 9), read.observe(full.copy(capturedAt = 9)))
    }

    @Test
    fun `dyes that come late are waited for`() {
        val read = RotationMenuRead()
        read.waits(empty, 20)
        read.waits(full, 4)
        assertEquals(full, read.observe(full))
    }

    @Test
    fun `half a rotation isn't taken for all of it`() {
        val read = RotationMenuRead()
        read.waits(one, 4)
        read.waits(full, 4)
        assertEquals(full, read.observe(full))
    }

    @Test
    fun `a menu that never fills is given up on before the cover goes`() {
        val read = RotationMenuRead()
        read.waits(empty, 34)
        assertEquals(empty, read.observe(empty))
        assertTrue(read.done)
    }

    @Test
    fun `dyes still arriving when time is up are left for the next opening`() {
        val read = RotationMenuRead()
        read.waits(empty, 32)
        read.waits(one, 2)
        assertEquals(empty, read.observe(full))
        assertTrue(read.done)
    }
}
