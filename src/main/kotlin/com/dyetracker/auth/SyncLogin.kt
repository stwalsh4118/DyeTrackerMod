package com.dyetracker.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64
import java.util.concurrent.TimeUnit

/** How long before it runs out the sync login is renewed. */
private val RENEW_BEFORE_MS = TimeUnit.DAYS.toMillis(7)

private val MS_PER_DAY = TimeUnit.DAYS.toMillis(1)
private val MS_PER_HOUR = TimeUnit.HOURS.toMillis(1)
private const val MS_PER_SECOND = 1000L

/** The account the mod is linked to and the [token] it syncs with. */
data class SyncLogin(val uuid: String, val username: String, val token: String)

/** When [token] (a JWT) runs out, in epoch ms; `null` when it can't be read. */
fun tokenExpiryMs(token: String): Long? = try {
    val payload = String(Base64.getUrlDecoder().decode(token.split('.')[1]), Charsets.UTF_8)
    Json.parseToJsonElement(payload).jsonObject["exp"]?.jsonPrimitive?.longOrNull?.times(MS_PER_SECOND)
} catch (e: Exception) {
    null
}

/** Whether a token running out at [expiryMs] has. One that can't be read is left for the server to judge. */
fun isExpired(expiryMs: Long?, nowMs: Long): Boolean = expiryMs != null && expiryMs <= nowMs

/** Whether a token running out at [expiryMs] should be renewed now: expired, or within [RENEW_BEFORE_MS] of it. */
fun renewalDue(expiryMs: Long?, nowMs: Long): Boolean = expiryMs != null && expiryMs - nowMs <= RENEW_BEFORE_MS

/** Whether two Minecraft UUIDs are the same player, dashed or not. */
fun sameUuid(a: String, b: String): Boolean = a.replace("-", "").equals(b.replace("-", ""), ignoreCase = true)

/**
 * What the player is told about their sync login: how long it has left and what happens then, e.g.
 * `23 days left, renews by itself`. [renewalFailed] is whether the last try to renew it didn't work.
 */
fun syncLoginText(expiryMs: Long?, nowMs: Long, renewalFailed: Boolean): String {
    val left = expiryMs?.minus(nowMs)
    val time = when {
        left == null -> "Active"
        left <= 0 -> "Expired"
        left < MS_PER_HOUR -> "Under an hour left"
        left < MS_PER_DAY -> "${count(roundUp(left, MS_PER_HOUR), "hour")} left"
        else -> "${count(roundUp(left, MS_PER_DAY), "day")} left"
    }
    val next = when {
        renewalFailed -> "couldn't renew"
        left != null && left <= 0 -> "renews at the next sync"
        else -> "renews by itself"
    }
    return "$time, $next"
}

/** [ms] in whole [unitMs], rounded up, so a login just renewed reads as 30 days. */
private fun roundUp(ms: Long, unitMs: Long): Long = (ms + unitMs - 1) / unitMs

private fun count(n: Long, unit: String): String = "$n $unit${if (n == 1L) "" else "s"}"
