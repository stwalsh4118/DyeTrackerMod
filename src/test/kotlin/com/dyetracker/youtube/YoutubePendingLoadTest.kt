package com.dyetracker.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Whether a load asked for before Chromium was ready is applied once it is (task 83-2, fix round 1). */
class YoutubePendingLoadTest {

    @Test
    fun `a pending load is applied while YouTube is on`() {
        assertEquals(URL, pendingLoadToApply(enabled = true, pendingUrl = URL))
    }

    @Test
    fun `a pending load is dropped when YouTube was turned off`() {
        assertNull(pendingLoadToApply(enabled = false, pendingUrl = URL))
    }

    @Test
    fun `nothing is applied when nothing is pending`() {
        assertNull(pendingLoadToApply(enabled = true, pendingUrl = null))
        assertNull(pendingLoadToApply(enabled = false, pendingUrl = null))
    }

    private companion object {
        const val URL = "http://localhost:8788/embed/youtube.html?v=dQw4w9WgXcQ&autoplay=1"
    }
}
