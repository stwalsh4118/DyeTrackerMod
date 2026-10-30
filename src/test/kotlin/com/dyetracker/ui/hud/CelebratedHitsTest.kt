package com.dyetracker.ui.hud

import com.dyetracker.ui.bounce.CornerHit
import com.dyetracker.ui.core.RenderContext
import com.dyetracker.ui.core.Size
import com.dyetracker.ui.core.Widget
import com.dyetracker.ui.core.WidgetPlacement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [celebratedHits] (task 83-5, Q23): a corner hit bursts unless its entry opted out with
 * `cornerCelebration = false`. Entries that don't set it keep bursting as before.
 */
class CelebratedHitsTest {

    private object FakeWidget : Widget {
        override fun measure(): Size = Size.ZERO
        override fun draw(ctx: RenderContext, x: Int, y: Int) {}
    }

    private class FakePlacement(override val id: String) : WidgetPlacement {
        override val x = 0.5f
        override val y = 0.5f
        override val scale = 1.0f
        override val visible = true
    }

    private fun entry(id: String) = HudWidgetEntry(FakePlacement(id), FakeWidget)

    private fun quietEntry(id: String) = HudWidgetEntry(FakePlacement(id), FakeWidget, cornerCelebration = false)

    private fun hit(id: String) = CornerHit(id, 0f, 0f, 10f, 10f)

    @Test
    fun `an entry celebrates its corner hits by default`() {
        assertTrue(HudWidgetEntry(FakePlacement(LOUD), FakeWidget).cornerCelebration)
    }

    @Test
    fun `hits from entries that celebrate all burst`() {
        val hits = listOf(hit(LOUD), hit(OTHER))
        assertEquals(hits, celebratedHits(hits, listOf(entry(LOUD), entry(OTHER))))
    }

    @Test
    fun `a hit from an entry that opted out does not burst, the others still do`() {
        val hits = listOf(hit(LOUD), hit(QUIET), hit(OTHER))
        val entries = listOf(entry(LOUD), quietEntry(QUIET), entry(OTHER))
        assertEquals(listOf(hit(LOUD), hit(OTHER)), celebratedHits(hits, entries))
    }

    @Test
    fun `no hits gives no bursts`() {
        assertEquals(emptyList(), celebratedHits(emptyList(), listOf(quietEntry(QUIET))))
    }

    @Test
    fun `a hit whose entry is gone still bursts`() {
        val hits = listOf(hit(LOUD))
        assertEquals(hits, celebratedHits(hits, listOf(quietEntry(QUIET))))
    }

    private companion object {
        const val LOUD = "rotation"
        const val QUIET = "youtube"
        const val OTHER = "gif-1"
    }
}
