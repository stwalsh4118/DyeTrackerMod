package com.dyetracker.auth

import com.dyetracker.config.ModConfig
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val NOW = 1_800_000_000_000L
private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** A token with [payload] as its claims. */
internal fun jwt(payload: String): String =
    "header.${Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray())}.signature"

/** Unit coverage for reading a sync login's expiry and saying it (PBI 94). */
class SyncLoginTest {

    @Test
    fun `expiry is read from the token in ms`() {
        assertEquals(1_800_000_000_000L, tokenExpiryMs(jwt("""{"sub":"a","username":"Zoë","exp":1800000000}""")))
    }

    @Test
    fun `an unreadable token has no expiry`() {
        listOf("", "abc", "a.b.c", "a.%%%.c", jwt("[]"), jwt("{}"), jwt("""{"exp":"soon"}"""), jwt("""{"exp":{}}""")).forEach {
            assertNull(tokenExpiryMs(it), it)
        }
    }

    @Test
    fun `renewal is due in the last week and after`() {
        assertFalse(renewalDue(NOW + 7 * DAY + 1, NOW))
        assertTrue(renewalDue(NOW + 7 * DAY, NOW))
        assertTrue(renewalDue(NOW - DAY, NOW))
        assertFalse(renewalDue(null, NOW))
    }

    @Test
    fun `uuids match dashed or not`() {
        assertTrue(sameUuid("1defec20-3a2e-408b-b120-e7815f438429", "1DEFEC203a2e408bb120e7815f438429"))
        assertFalse(sameUuid("", "1defec203a2e408bb120e7815f438429"))
    }

    @Test
    fun `text says the time left and what happens next`() {
        fun text(left: Long, failed: Boolean = false) = syncLoginText(NOW + left, NOW, failed)
        assertEquals("30 days left, renews by itself", text(30 * DAY))
        assertEquals("1 day left, renews by itself", text(DAY))
        assertEquals("30 days left, renews by itself", text(30 * DAY - 1))
        assertEquals("24 hours left, renews by itself", text(DAY - 1))
        assertEquals("1 hour left, renews by itself", text(HOUR))
        assertEquals("Under an hour left, renews by itself", text(HOUR - 1))
        assertEquals("Expired, renews at the next sync", text(0))
        assertEquals("Expired, couldn't renew", text(-DAY, failed = true))
        assertEquals("3 days left, couldn't renew", text(3 * DAY, failed = true))
        assertEquals("Active, renews by itself", syncLoginText(null, NOW, false))
    }

    @Test
    fun `a renewed login is saved only over the one it renews`() {
        val old = SyncLogin("uuid", "OldName", "old")
        val renewed = SyncLogin("uuid", "NewName", "new")
        val linked = ModConfig().withLogin(old)

        assertEquals(ModConfig().withLogin(renewed), linked.withRenewed(old, renewed))
        assertNull(ModConfig().withRenewed(old, renewed), "unlinked meanwhile")
        assertNull(linked.copy(authToken = "other").withRenewed(old, renewed), "linked again meanwhile")
        assertNull(linked.copy(linkedUuid = "other").withRenewed(old, renewed), "another account")
    }
}
