package com.dyetracker.rotation

import com.dyetracker.config.ModConfig
import com.dyetracker.data.DyeRotation
import com.dyetracker.ui.theme.DyeThemeColors
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Unit coverage for the rotation reveal's reels, and for when it plays (PBI 95). */
class RevealTimelineTest {

    private val pool = DyeThemeColors.COLORS.keys.toList()
    private val rotation = DyeRotation(
        dyeIds = listOf("midnight", "iceberg", "celeste"),
        boosts = mapOf("midnight" to 3, "iceberg" to 2, "celeste" to 2),
        skyblockYear = 468,
    )

    private fun timeline(seed: Int = 1) = assertNotNull(RevealTimeline.of(rotation, pool, Random(seed)))

    @Test
    fun `every reel stops on its own dye, the 3x one last`() {
        repeat(50) { seed ->
            val timeline = timeline(seed)
            assertEquals(listOf("iceberg", "celeste", "midnight"), timeline.reels.map { it.prize.dyeId })
            assertEquals(timeline.reels.sortedBy { it.stopMs }, timeline.reels)
            for (reel in timeline.reels) {
                assertEquals(reel.prize.dyeId, reel.tiles[reel.winner])
                assertTrue(abs(reel.position(reel.stopMs) - reel.winner) < 0.5f, "the marker is on the winner")
                assertEquals(reel.winner.toFloat(), reel.position(timeline.resultMs), 0.001f)
            }
        }
    }

    @Test
    fun `reels only move forward, slow down and don't jump when they stop`() {
        for (reel in timeline().reels) {
            val steps = (0..reel.stopMs step 50).map { reel.position(it) }.zipWithNext { a, b -> b - a }
            assertTrue(steps.all { it >= 0f })
            assertTrue(steps.zipWithNext().all { (a, b) -> b <= a + 0.001f })
            assertEquals(reel.position(reel.stopMs - 1), reel.position(reel.stopMs), 0.01f)
        }
    }

    @Test
    fun `no dye sits next to itself and the tiles fill the strip to both sides`() {
        repeat(50) { seed ->
            for (reel in timeline(seed).reels) {
                assertTrue(reel.tiles.zipWithNext().all { (a, b) -> a != b })
                assertTrue(reel.position(0) >= 6f && reel.tiles.size - 1 - reel.winner >= 6)
            }
        }
    }

    @Test
    fun `a click goes to the result, then closes`() {
        val timeline = timeline()
        val lastStop = timeline.reels.last().stopMs
        assertEquals(lastStop, timeline.skipFrom(1_000), "it still lands")
        assertEquals(lastStop + 100, timeline.skipFrom(lastStop + 100), "a double click doesn't close it")
        assertEquals(timeline.fadeMs, timeline.skipFrom(timeline.resultMs))
        assertEquals(timeline.fadeMs + 10, timeline.skipFrom(timeline.fadeMs + 10))
        assertEquals(1f, timeline.cover(timeline.fadeMs))
        assertEquals(0f, timeline.cover(timeline.endMs))
        assertEquals(0f, timeline.darkness(timeline.fadeMs))
        val dark = (timeline.fadeMs..timeline.endMs).first { timeline.darkness(it) >= 1f }
        assertEquals(1f, timeline.cover(dark), "the reels are gone before the menu shows")
    }

    @Test
    fun `the last to stop is in the middle row`() {
        val boosts = mapOf("midnight" to 3)
        fun rows(vararg dyes: String) =
            assertNotNull(RevealTimeline.of(DyeRotation(dyes.toList(), boosts = boosts), pool)).let { it.reels.indices.map(it::row) }
        assertEquals(listOf(0, 2, 1), timeline().let { it.reels.indices.map(it::row) })
        assertEquals(listOf(0), rows("midnight"))
        assertEquals(listOf(0, 1), rows("jade", "midnight"))
        assertEquals(listOf(0, 1, 3, 2), rows("jade", "mango", "pelt", "midnight"))
    }

    @Test
    fun `the reels stop on the beats of the tension track`() {
        assertEquals(listOf(4_000L, 5_600L, 8_800L), timeline().reels.map { it.stopMs })
    }

    @Test
    fun `dyes the player wants land bigger, and a wanted 3x is the jackpot`() {
        fun hits(vararg wanted: String) =
            assertNotNull(RevealTimeline.of(rotation, pool, wanted = wanted.toSet())).reels.map { it.prize.hit }
        assertEquals(listOf(RevealHit.NORMAL, RevealHit.NORMAL, RevealHit.TOP), hits("jade"))
        assertEquals(listOf(RevealHit.NORMAL, RevealHit.WANTED, RevealHit.JACKPOT), hits("celeste", "midnight"))
    }

    @Test
    fun `sounds follow the reels, and a skip sounds only the last one`() {
        val timeline = timeline()
        assertTrue(timeline.ticked(0, 200))
        assertFalse(timeline.ticked(timeline.resultMs, timeline.fadeMs))
        assertEquals("iceberg", timeline.stoppedBetween(3_990, 4_010)?.prize?.dyeId)
        assertEquals("midnight", timeline.stoppedBetween(1_000, timeline.skipFrom(1_000))?.prize?.dyeId)
        assertNull(timeline.stoppedBetween(timeline.resultMs, timeline.endMs))
    }

    @Test
    fun `a rotation without dyes has no reveal, one without boosts does`() {
        assertNull(RevealTimeline.of(DyeRotation(), pool))
        val plain = assertNotNull(RevealTimeline.of(DyeRotation(listOf("jade")), pool))
        assertEquals(RevealPrize("jade", 1), plain.reels.single().prize)
    }

    @Test
    fun `the strips fit a small and a large screen`() {
        for (height in listOf(240, 270, 360, 540, 1080)) {
            assertTrue(30 + 3 * (stripHeight(3, height) + 16) + 16 <= height, "$height")
        }
    }

    @Test
    fun `only another year is a new rotation`() {
        assertTrue(isNewRotation(null, rotation))
        assertTrue(isNewRotation(DyeRotation(), rotation))
        assertTrue(isNewRotation(rotation.copy(skyblockYear = 467), rotation))
        assertFalse(isNewRotation(rotation, rotation.copy(capturedAt = 5, dyeIds = rotation.dyeIds.take(2))))
        assertFalse(isNewRotation(rotation, DyeRotation()))
    }

    @Test
    fun `without a year the dyes decide`() {
        val unknown = rotation.copy(skyblockYear = null)
        assertFalse(isNewRotation(unknown, rotation.copy(dyeIds = rotation.dyeIds.reversed())))
        assertTrue(isNewRotation(unknown, rotation.copy(dyeIds = listOf("jade", "iceberg", "celeste"))))
    }

    @Test
    fun `a new rotation is expected from the turn of the year`() {
        val start = 1_560_275_700_000L + 467 * 446_400_000L
        assertEquals(467, skyblockYear(start - 1))
        assertEquals(468, skyblockYear(start))
        assertFalse(expectsNewRotation(rotation, start))
        assertTrue(expectsNewRotation(rotation, start + 446_400_000L))
        assertTrue(expectsNewRotation(null, start))
        assertFalse(expectsNewRotation(rotation.copy(skyblockYear = null), start))
    }

    @Test
    fun `the reveal is on for config files from before it`() {
        val config = Json.decodeFromString<ModConfig>("{}")
        assertTrue(config.rotationRevealEnabled)
        assertTrue(config.wantedDyes.isEmpty())
    }
}
