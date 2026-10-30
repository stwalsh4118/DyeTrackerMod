package com.dyetracker.ui.edit

import com.dyetracker.ui.core.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [toWidgetLocal] and [regionHit] (task 83-10): the edit screen maps a screen point into a widget's
 * own GUI pixels (before its placement scale) and asks whether it lands in the widget's interactive
 * area.
 */
class InteractiveRegionHitTest {

    private val rect = Rect(100, 50, 200, 120)
    private val area = Rect(1, 11, 98, 48)

    @Test
    fun `a screen point is mapped to widget-local pixels at scale 1`() {
        assertEquals(10.0 to 20.0, toWidgetLocal(rect, 1f, 110.0, 70.0))
    }

    @Test
    fun `a screen point is divided by the placement scale`() {
        assertEquals(5.0 to 10.0, toWidgetLocal(rect, 2f, 110.0, 70.0))
    }

    @Test
    fun `a point inside the area is a hit, in local pixels`() {
        assertEquals(20.0 to 30.0, regionHit(rect, 2f, area, 140.0, 110.0))
    }

    @Test
    fun `a point on the area's edges is a hit`() {
        assertEquals(1.0 to 11.0, regionHit(rect, 2f, area, 102.0, 72.0))
        assertEquals(99.0 to 59.0, regionHit(rect, 2f, area, 298.0, 168.0))
    }

    @Test
    fun `a point above the area, on the grab bar, is no hit`() {
        assertNull(regionHit(rect, 2f, area, 140.0, 60.0))
    }

    @Test
    fun `a point just outside the area is no hit`() {
        assertNull(regionHit(rect, 2f, area, 101.0, 110.0))
        assertNull(regionHit(rect, 2f, area, 140.0, 169.0))
    }

    @Test
    fun `an empty area is never hit`() {
        assertNull(regionHit(rect, 1f, Rect(0, 0, 0, 0), 100.0, 50.0))
        assertNull(regionHit(rect, 1f, Rect(0, 0, 0, 0), 150.0, 100.0))
    }
}
