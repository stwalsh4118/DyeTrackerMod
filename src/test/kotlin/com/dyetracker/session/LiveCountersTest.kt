package com.dyetracker.session

import com.dyetracker.api.SessionCounterGain
import com.dyetracker.api.SessionDetail
import com.dyetracker.data.CopperDyeData
import com.dyetracker.data.DroppedDye
import com.dyetracker.data.DyeCollection
import com.dyetracker.data.FossilDyeData
import com.dyetracker.data.HollyDyeData
import com.dyetracker.data.MineshaftPity
import com.dyetracker.data.MochaDyeData
import com.dyetracker.data.PlayerRngData
import com.dyetracker.data.PotionTier
import com.dyetracker.data.TreasureDyeData
import com.dyetracker.data.VisitorEntry
import com.dyetracker.data.VisitorLogbookData
import com.dyetracker.data.VisitorRarity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Unit coverage for the session HUD's live counters (89-9): the mod's synced RNG payload flattened
 * to the API's `rng.` counter keys (nested maps, aliases, local-only data left out), the live gain
 * (the last tick's gain plus what the mod counted since, never less on a local drop), the label,
 * and how a new detail is paired with the counters it is measured against.
 */
class LiveCountersTest {

    private fun detail(vararg counters: Pair<String, Double>) = SessionDetail(
        id = 1,
        status = SESSION_STATUS_RUNNING,
        counters = counters.map { (key, gained) -> SessionCounterGain(key, gained) },
    )

    // --- flattenRngCounters --------------------------------------------------

    @Test
    fun `flatten prefixes nested numeric leaves with rng`() {
        val counters = flattenRngCounters(
            PlayerRngData(
                fossilDye = FossilDyeData(excavations = 4),
                treasureDye = TreasureDyeData(goodCatches = 1, greatCatches = 2, outstandingCatches = 0),
                copperDye = CopperDyeData(mapOf(VisitorRarity.RARE to 7)),
                mochaDye = MochaDyeData(mapOf(PotionTier.VII to 3)),
                hollyDye = HollyDyeData(mapOf("RARE|+20,000 Coins" to 2)),
            ),
        )

        assertEquals(
            mapOf(
                "rng.fossilDye.excavations" to 4L,
                "rng.treasureDye.goodCatches" to 1L,
                "rng.treasureDye.greatCatches" to 2L,
                "rng.treasureDye.outstandingCatches" to 0L,
                "rng.copperDye.visitorsSeen.RARE" to 7L,
                "rng.mochaDye.potionsByTier.VII" to 3L,
                "rng.hollyDye.giftRewards.RARE|+20,000 Coins" to 2L,
            ),
            counters,
        )
    }

    @Test
    fun `flatten maps the mineshaft pity to the API's column name`() {
        val counters = flattenRngCounters(PlayerRngData(mineshaftPity = MineshaftPity(120)))

        assertEquals(mapOf("rng.mineshaftPity" to 120L), counters)
    }

    @Test
    fun `flatten leaves out the local-only collection and logbook`() {
        val counters = flattenRngCounters(
            PlayerRngData(
                dyeCollection = DyeCollection("p1", listOf(DroppedDye("bone", count = 2)), lastUpdated = 5),
                visitorLogbook = VisitorLogbookData(mapOf("Jacob" to VisitorEntry("Jacob", VisitorRarity.RARE, 3))),
            ),
        )

        assertEquals(emptyMap(), counters)
    }

    @Test
    fun `flatten of no data is empty`() {
        assertEquals(emptyMap(), flattenRngCounters(PlayerRngData()))
    }

    // --- liveCounters --------------------------------------------------------

    @Test
    fun `live gain is the tick gain plus the local rise since the tick`() {
        val live = liveCounters(
            detail("rng.fossilDye.excavations" to 3.0),
            localAtTick = mapOf("rng.fossilDye.excavations" to 10L),
            localNow = mapOf("rng.fossilDye.excavations" to 12L),
        )

        assertEquals(listOf(LiveCounter("rng.fossilDye.excavations", "Fossil Dye excavations", 5)), live)
    }

    @Test
    fun `a local drop never subtracts from the tick gain`() {
        val live = liveCounters(
            detail("rng.fossilDye.excavations" to 3.0),
            localAtTick = mapOf("rng.fossilDye.excavations" to 10L),
            localNow = mapOf("rng.fossilDye.excavations" to 0L),
        )

        assertEquals(3, live.single().gained)
    }

    @Test
    fun `a counter missing locally keeps its tick gain`() {
        val live = liveCounters(
            detail("rng.fossilDye.excavations" to 3.0),
            localAtTick = mapOf("rng.fossilDye.excavations" to 10L),
            localNow = emptyMap(),
        )

        assertEquals(3, live.single().gained)
    }

    @Test
    fun `a key only local shows its rise since the tick`() {
        val live = liveCounters(
            detail(),
            localAtTick = mapOf("rng.darkPurpleDye.auctionsAttended" to 2L),
            localNow = mapOf("rng.darkPurpleDye.auctionsAttended" to 3L, "rng.fossilDye.excavations" to 9L),
        )

        assertEquals(
            listOf(
                LiveCounter("rng.fossilDye.excavations", "Fossil Dye excavations", 9),
                LiveCounter("rng.darkPurpleDye.auctionsAttended", "Dark Purple Dye auctions attended", 1),
            ),
            live,
        )
    }

    @Test
    fun `an unchanged local counter with no tick gain is not listed`() {
        val local = mapOf("rng.fossilDye.excavations" to 9L)

        assertEquals(emptyList(), liveCounters(detail(), localAtTick = local, localNow = local))
    }

    @Test
    fun `counters outside rng are not live counters`() {
        val live = liveCounters(detail("slayer.zombie.xp" to 500.0), emptyMap(), emptyMap())

        assertEquals(emptyList(), live)
    }

    @Test
    fun `a rising mineshaft pity is not a counter`() {
        val live = liveCounters(
            detail(),
            localAtTick = mapOf("rng.mineshaftPity" to 100L),
            localNow = mapOf("rng.mineshaftPity" to 140L),
        )

        assertEquals(emptyList(), live)
    }

    @Test
    fun `live counters run from the biggest gain, then by key`() {
        val live = liveCounters(
            detail("rng.treasureDye.goodCatches" to 2.0, "rng.fossilDye.excavations" to 2.0, "rng.nyanzaDye.commissionsCompleted" to 5.0),
            emptyMap(),
            emptyMap(),
        )

        assertEquals(
            listOf("rng.nyanzaDye.commissionsCompleted", "rng.fossilDye.excavations", "rng.treasureDye.goodCatches"),
            live.map { it.key },
        )
    }

    @Test
    fun `a refreshed detail with the baseline from the refresh does not count twice`() {
        // Ticked at fossil 10; 5 excavations later a newer snapshot holds them (gain 5), and a status
        // refresh pairs that detail with the counters then (15): only the rise after it adds.
        val refreshed = withDetail(null, detail("rng.fossilDye.excavations" to 5.0)) {
            mapOf("rng.fossilDye.excavations" to 15L)
        }!!

        assertEquals(5, liveCounters(refreshed.detail, refreshed.localAtTick, mapOf("rng.fossilDye.excavations" to 15L)).single().gained)
        assertEquals(6, liveCounters(refreshed.detail, refreshed.localAtTick, mapOf("rng.fossilDye.excavations" to 16L)).single().gained)
    }

    // --- withDetail ----------------------------------------------------------

    @Test
    fun `withDetail pairs a new detail with the counters now`() {
        val old = CurrentSession(detail(), mapOf("rng.fossilDye.excavations" to 10L))
        val fresh = detail("rng.fossilDye.excavations" to 5.0)

        val next = withDetail(old, fresh) { mapOf("rng.fossilDye.excavations" to 15L) }

        assertEquals(CurrentSession(fresh, mapOf("rng.fossilDye.excavations" to 15L)), next)
    }

    @Test
    fun `withDetail re-pairs a new detail of the same session`() {
        val old = CurrentSession(detail(), mapOf("rng.fossilDye.excavations" to 10L))

        val next = withDetail(old, detail()) { mapOf("rng.fossilDye.excavations" to 15L) }

        assertEquals(mapOf("rng.fossilDye.excavations" to 15L), next?.localAtTick)
    }

    @Test
    fun `withDetail keeps the baseline when the detail it holds is set again`() {
        val held = detail()
        val old = CurrentSession(held, mapOf("rng.fossilDye.excavations" to 10L))

        val next = withDetail(old, held) { error("a kept detail must not read the counters again") }

        assertSame(old, next)
    }

    @Test
    fun `withDetail of no detail is no session`() {
        val old = CurrentSession(detail(), emptyMap())

        assertNull(withDetail(old, null) { error("no detail must not read the counters") })
    }

    // --- refreshedDetail -----------------------------------------------------

    @Test
    fun `a refresh at the snapshot held keeps the detail held`() {
        val held = SessionDetail(id = 1, status = SESSION_STATUS_RUNNING, to = 100L, durationMs = 1_000L)
        val fetched = held.copy(durationMs = 2_000L)

        assertSame(held, refreshedDetail(held, fetched))
    }

    @Test
    fun `a refresh at a newer snapshot takes the fetched detail`() {
        val held = SessionDetail(id = 1, status = SESSION_STATUS_RUNNING, to = 100L)
        val fetched = held.copy(to = 200L)

        assertSame(fetched, refreshedDetail(held, fetched))
    }

    @Test
    fun `a refresh finding another session takes it`() {
        val held = SessionDetail(id = 1, status = SESSION_STATUS_RUNNING, to = 100L)
        val fetched = held.copy(id = 2)

        assertSame(fetched, refreshedDetail(held, fetched))
    }

    @Test
    fun `a refresh of a stopped session that runs again elsewhere takes the running one`() {
        val held = SessionDetail(id = 1, status = "ended", to = 100L)
        val fetched = held.copy(status = SESSION_STATUS_RUNNING)

        assertSame(fetched, refreshedDetail(held, fetched))
    }

    @Test
    fun `a refresh finding no session clears it`() {
        assertNull(refreshedDetail(SessionDetail(id = 1, status = SESSION_STATUS_RUNNING), null))
    }

    @Test
    fun `a refresh with nothing held takes the fetched detail`() {
        val fetched = SessionDetail(id = 1, status = SESSION_STATUS_RUNNING)

        assertSame(fetched, refreshedDetail(null, fetched))
    }

    // --- counterLabel --------------------------------------------------------

    @Test
    fun `label is the last two segments split and capitalised`() {
        assertEquals("Fossil Dye excavations", counterLabel("rng.fossilDye.excavations"))
        assertEquals("Treasure Dye good catches", counterLabel("rng.treasureDye.goodCatches"))
        assertEquals("Archfiend Dye high class dice rolls", counterLabel("rng.archfiendDye.highClassDiceRolls"))
    }

    @Test
    fun `label keeps an upper-case map key as it is`() {
        assertEquals("Potions By Tier VII", counterLabel("rng.mochaDye.potionsByTier.VII"))
        assertEquals("Visitors Seen RARE", counterLabel("rng.copperDye.visitorsSeen.RARE"))
        assertEquals("Gift Rewards RARE|+20,000 Coins", counterLabel("rng.hollyDye.giftRewards.RARE|+20,000 Coins"))
    }

    @Test
    fun `label of a single segment is that segment capitalised`() {
        assertEquals("Mineshaft Pity", counterLabel("rng.mineshaftPity"))
    }
}
