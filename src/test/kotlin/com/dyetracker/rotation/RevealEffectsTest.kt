package com.dyetracker.rotation

import com.dyetracker.data.DyeRotation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Unit coverage for the rotation reveal's movement and particles (PBI 95). */
class RevealEffectsTest {

    private val timeline = assertNotNull(
        RevealTimeline.of(
            DyeRotation(listOf("midnight", "iceberg", "celeste"), boosts = mapOf("midnight" to 3, "iceberg" to 2)),
            listOf("jade", "aurora", "mango", "pelt"), Random(1),
        )
    )
    private val top = timeline.reels.last()

    @Test
    fun `strips slide in one after another and end exactly in place`() {
        assertEquals(1f, introOffset(0, 0), 0.001f)
        assertTrue(introOffset(2, 200) > introOffset(0, 200))
        for (index in 0..2) assertEquals(0f, introOffset(index, 1_000), 0.001f)
    }

    @Test
    fun `tension builds up to the stop and lets go after it`() {
        assertEquals(0f, tension(top, 0))
        assertTrue(tension(top, top.stopMs - 400) > tension(top, top.stopMs - 1_500))
        assertEquals(1f, tension(top, top.stopMs), 0.001f)
        assertEquals(0f, tension(top, timeline.resultMs))
    }

    @Test
    fun `a winner lands large and settles`() {
        assertTrue(winnerScale(0) > 1.5f)
        for (since in 400L..8_000L step 50) assertTrue(winnerScale(since) in 1.07f..1.13f)
    }

    @Test
    fun `the starburst bursts open past its size and then pulses around it`() {
        assertEquals(0.15f, burstScale(0), 0.001f)
        assertTrue((0L..650L step 10).maxOf { burstScale(it) } > 1.05f)
        for (since in 650L..8_000L step 50) assertTrue(burstScale(since) in 0.94f..1.06f)
    }

    @Test
    fun `the starburst's art is in the jar, with smooth scaling`() {
        val art = "/assets/dyetracker/reveal/starburst.png"
        assertNotNull(javaClass.getResource(art))
        assertTrue("\"blur\": true" in assertNotNull(javaClass.getResource("$art.mcmeta")).readText())
    }

    @Test
    fun `only landings shake the screen, and a 3x one the most`() {
        fun reach(from: Long) = (from..from + 100 step 5).maxOf { abs(shake(timeline.reels, it).first) }
        assertEquals(0f to 0f, shake(timeline.reels, 1_000))
        assertEquals(0f to 0f, shake(timeline.reels, top.stopMs + 1_000))
        assertTrue(reach(top.stopMs) > reach(timeline.reels.first().stopMs))
    }

    @Test
    fun `hearts beat only before a 3x dye`() {
        assertTrue(heartbeatBetween(timeline.reels, top.stopMs - 2_600, top.stopMs))
        assertFalse(heartbeatBetween(timeline.reels, 0, 1_000))
        assertFalse(heartbeatBetween(timeline.reels.dropLast(1), 0, timeline.endMs))
    }

    @Test
    fun `sparks start at the dye and are gone before the reveal closes`() {
        val sparks = sparks(RevealHit.JACKPOT.force, Random(1))
        assertTrue(sparks.size > sparks(RevealHit.NORMAL.force, Random(1)).size)
        for (spark in sparks) {
            assertEquals(0f, spark.x(0), 0.001f)
            assertEquals(0f, spark.y(0), 0.001f)
            assertEquals(1f, spark.alpha(0))
            assertEquals(0f, spark.alpha(1_500))
        }
    }

    @Test
    fun `confetti falls in from above, in the rotation's colors`() {
        for (piece in confetti(50, 3, Random(1))) {
            assertTrue(piece.y(0) <= 0f && piece.y(5_000) > 0f)
            assertTrue(piece.color in 0..2)
        }
    }

    @Test
    fun `a jackpot strikes again and again, any other 3x once`() {
        assertEquals(100, RevealHit.JACKPOT.sinceBlow(100))
        assertEquals(50, RevealHit.JACKPOT.sinceBlow(1_250))
        assertEquals(1_250, RevealHit.TOP.sinceBlow(1_250))
        assertEquals(-5, RevealHit.JACKPOT.sinceBlow(-5))
    }

    @Test
    fun `every sound is in the jar`() {
        val sounds = Json.parseToJsonElement(
            assertNotNull(javaClass.getResource("/assets/dyetracker/sounds.json")).readText()
        ).jsonObject
        assertEquals(
            setOf("tension", "tick", "heartbeat", "hit_1", "hit_2", "hit_wanted", "hit_top", "hit_jackpot"),
            sounds.keys.map { it.removePrefix("reveal.") }.toSet(),
        )
        for (key in sounds.keys) {
            assertNotNull(javaClass.getResource("/assets/dyetracker/sounds/${key.replace('.', '/')}.ogg"), key)
        }
    }
}
