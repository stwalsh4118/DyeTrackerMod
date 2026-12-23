package com.dyetracker.auth

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val START = 1_800_000_000_000L
private const val DAY = 86_400_000L
private const val UUID = "1defec203a2e408bb120e7815f438429"

/** Unit coverage for when [LoginRenewer] renews, and what it does when that fails (PBI 94). */
class LoginRenewerTest {
    private var now = START
    private var saved: SyncLogin? = null
    private var proofs = 0
    private var proofError: String? = null
    private var beforeSave: () -> Unit = {}
    private val lapsed = mutableListOf<String>()

    private val renewer = LoginRenewer(
        login = { saved },
        prove = {
            proofs++
            beforeSave()
            proofError?.let { LoginResult.Failed(it) } ?: LoginResult.Ok(login(daysLeft = 30))
        },
        replace = { current, renewed -> (saved == current).also { if (it) saved = renewed } },
        onLapsed = { lapsed += it.message },
        nowMs = { now },
    )

    private fun login(daysLeft: Long) = SyncLogin(UUID, "OdinDye", jwt("""{"exp":${(now + daysLeft * DAY) / 1000}}"""))

    @Test
    fun `a fresh login is left alone`() {
        saved = login(daysLeft = 20)
        renewer.renewIfDue()
        assertEquals(0, proofs)
        assertEquals("20 days left, renews by itself", renewer.timeLeftText())
    }

    @Test
    fun `a login in its last week and an expired one are renewed`() {
        for (daysLeft in listOf(3L, -40L)) {
            now += DAY
            saved = login(daysLeft)
            renewer.renewIfDue()
            assertEquals("30 days left, renews by itself", renewer.timeLeftText())
        }
        assertEquals(2, proofs)
        assertTrue(lapsed.isEmpty())
    }

    @Test
    fun `unlinked does nothing`() {
        renewer.renewIfDue()
        assertFalse(renewer.renewRefused("old"))
        assertIs<LoginResult.Failed>(renewer.renewNow())
        assertNull(renewer.timeLeftText())
        assertEquals(0, proofs)
    }

    @Test
    fun `a failure keeps the login and is only announced once it has lapsed`() {
        saved = login(daysLeft = 3)
        proofError = "Mojang is down"
        val before = saved

        renewer.renewIfDue()
        assertEquals(before, saved)
        assertEquals("3 days left, couldn't renew", renewer.timeLeftText())
        assertTrue(lapsed.isEmpty())

        now += 4 * DAY
        renewer.renewIfDue()
        assertEquals(listOf("Mojang is down"), lapsed)
    }

    @Test
    fun `automatic tries are a minute apart, the player's own is not held back`() {
        saved = login(daysLeft = -1)
        proofError = "Mojang is down"
        renewer.renewIfDue()
        now += 59_999
        renewer.renewIfDue()
        assertFalse(renewer.renewRefused(saved!!.token))
        assertEquals(1, proofs)

        now += 1
        renewer.renewIfDue()
        assertEquals(2, proofs)

        proofError = null
        assertIs<LoginResult.Ok>(renewer.renewNow())
        assertNull(renewer.lastFailure())
    }

    @Test
    fun `a refused token is renewed even when it hasn't run out`() {
        saved = login(daysLeft = 20)
        assertTrue(renewer.renewRefused(saved!!.token))
        assertEquals(1, proofs)
    }

    @Test
    fun `a refused token that was already replaced is not renewed again`() {
        saved = login(daysLeft = 20)
        assertTrue(renewer.renewRefused("an older token"))
        assertEquals(0, proofs)
    }

    @Test
    fun `unlinking while a renewal runs stays unlinked`() {
        saved = login(daysLeft = 1)
        beforeSave = { saved = null }
        renewer.renewIfDue()
        assertNull(saved)
        assertNull(renewer.lastFailure())
    }

    @Test
    fun `linking again while an expired login renews is not announced and uses the new login`() {
        saved = login(daysLeft = -1)
        val linkedAgain = login(daysLeft = 29)
        beforeSave = { saved = linkedAgain }
        assertTrue(renewer.renewRefused(saved!!.token))
        assertEquals(linkedAgain, saved)
        assertTrue(lapsed.isEmpty())
    }

    @Test
    fun `a refused request is sent once more with the new token`() {
        saved = login(daysLeft = 20)
        val old = saved!!.token
        val sent = mutableListOf<String>()
        val answer = renewer.sendWithLogin(refused = { it == 401 }) { token ->
            sent += token
            if (token == old) 401 else 200
        }
        assertEquals(200, answer)
        assertEquals(listOf(old, saved!!.token), sent)
    }

    @Test
    fun `a request refused for good is not sent in a loop`() {
        saved = login(daysLeft = 20)
        var sent = 0
        assertEquals(401, renewer.sendWithLogin(refused = { it == 401 }) { sent++; 401 })
        assertEquals(2, sent)
        assertEquals(401, renewer.sendWithLogin(refused = { it == 401 }) { sent++; 401 })
        assertEquals(3, sent)
        saved = null
        assertNull(renewer.sendWithLogin(refused = { it == 401 }) { 200 })
    }

    @Test
    fun `requests waiting on one renewal don't start their own`() {
        saved = login(daysLeft = -1)
        val proving = CountDownLatch(1)
        val finish = CountDownLatch(1)
        beforeSave = {
            proving.countDown()
            finish.await()
        }
        val first = thread { renewer.renewIfDue() }
        proving.await()
        val second = thread { renewer.renewIfDue() }
        finish.countDown()
        first.join()
        second.join()
        assertEquals(1, proofs)
    }
}
