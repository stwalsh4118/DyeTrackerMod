package com.dyetracker.session

import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SyncRngDataRequest
import com.dyetracker.data.PlayerRngData
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlin.math.max
import kotlin.math.roundToLong

/*
 * The session HUD's live counters (PBI 89): the mod's own RNG counters tick on the HUD between the
 * session's snapshots. The mod's synced payload is flattened to the keys the API gives a session's
 * `counters` (`rng.fossilDye.excavations`), so a tick's gain and what the mod counted since add up
 * key by key. Pure, so it is unit-tested without a client.
 */

/** One mod counter a running session gained on: its API [key], a readable [label] and how much it [gained]. */
data class LiveCounter(val key: String, val label: String, val gained: Long)

/**
 * A session [detail] and the mod's counters ([flattenRngCounters]) when it arrived, its
 * [localAtTick]: the HUD's live counters add only what the mod counts after that. One value, so a
 * reader never pairs a detail with another detail's counters.
 */
data class CurrentSession(val detail: SessionDetail, val localAtTick: Map<String, Long>)

/** Separates the segments of a counter key, as the API joins them. */
private const val COUNTER_KEY_SEPARATOR = "."

/** The key segment the API puts the mod's RNG counters under. */
private const val RNG_COUNTER_ROOT = "rng"

/** The start of every RNG counter key. */
private const val RNG_KEY_PREFIX = RNG_COUNTER_ROOT + COUNTER_KEY_SEPARATOR

/** How many trailing key segments a label is made of. */
private const val LABEL_SEGMENTS = 2

/** The sync request's send time, which is not a counter. */
private const val MOD_TIMESTAMP_FIELD = "modTimestamp"

/**
 * Mod keys whose API key differs. The API stores the mineshaft pity as the bare
 * `rng_data.mineshaft_pity` integer (`pityValue` unwrapped), so its key has no `pityValue` segment.
 * Every other synced field keeps the mod's serial name, as the API stores the JSON as sent.
 */
private val RNG_KEY_ALIASES: Map<String, String> = mapOf(
    "rng.mineshaftPity.pityValue" to "rng.mineshaftPity",
)

/**
 * Keys that are never a live counter. The API never lists the mineshaft pity in a session's
 * counters (a pity value is not a counter), so a local rise would show between ticks only.
 */
private val RNG_NON_COUNTER_KEYS: Set<String> = setOf("rng.mineshaftPity")

/**
 * The fields the mod syncs to `rng_data` ([SyncRngDataRequest] without its send time). The local-only
 * dye collection and Visitor's Logbook union are not counters the API keeps.
 */
private val SYNCED_FIELDS: Set<String> = SyncRngDataRequest.serializer().descriptor.elementNames.toSet() - MOD_TIMESTAMP_FIELD

/** Encodes defaults too, so a counter still at 0 has its key. */
private val counterJson = Json { encodeDefaults = true }

/** Splits a camelCase key segment into its words. */
private val CAMEL_CASE_BOUNDARY = Regex("(?<=[a-z0-9])(?=[A-Z])")

/** A camelCase hump (`Catches` in `goodCatches`), lower-cased in a counter's name. */
private val CAMEL_HUMP = Regex("[A-Z][a-z]+")

/**
 * The numeric leaves of [data]'s synced RNG payload as `rng.`-prefixed dotted keys (map entries by
 * key, array elements by index), with [RNG_KEY_ALIASES] applied: the keys the API gives a session's
 * `counters`.
 */
fun flattenRngCounters(data: PlayerRngData): Map<String, Long> {
    val payload = counterJson.encodeToJsonElement(PlayerRngData.serializer(), data).jsonObject
    val counters = LinkedHashMap<String, Long>()
    payload.filterKeys { it in SYNCED_FIELDS }.forEach { (field, value) ->
        collectCounters(value, RNG_KEY_PREFIX + field, counters)
    }
    return counters
}

private fun collectCounters(value: JsonElement, key: String, counters: MutableMap<String, Long>) {
    when (value) {
        is JsonObject -> value.forEach { (field, child) -> collectCounters(child, key + COUNTER_KEY_SEPARATOR + field, counters) }
        is JsonArray -> value.forEachIndexed { index, child -> collectCounters(child, key + COUNTER_KEY_SEPARATOR + index, counters) }
        is JsonPrimitive -> if (!value.isString) value.longOrNull?.let { counters[RNG_KEY_ALIASES[key] ?: key] = it }
    }
}

/**
 * The live counters of [detail]: every `rng.` key in its counters or whose value in [localNow] rose
 * above [localAtTick] (both from [flattenRngCounters]; [localAtTick] at the session's last start,
 * tick or resume). Each gained the tick's gain (0 without one) plus the local rise since, never
 * less: a local drop (a reset) adds 0. Biggest gain first, then by key.
 */
fun liveCounters(detail: SessionDetail, localAtTick: Map<String, Long>, localNow: Map<String, Long>): List<LiveCounter> {
    val tickGains = detail.counters
        .filter { it.key.startsWith(RNG_KEY_PREFIX) }
        .associate { it.key to it.gained.roundToLong() }
    val risen = localNow.filter { (key, value) -> value > (localAtTick[key] ?: 0L) }.keys
    return (tickGains.keys + risen)
        .filter { it !in RNG_NON_COUNTER_KEYS }
        .map { key ->
            val localRise = max(0L, (localNow[key] ?: 0L) - (localAtTick[key] ?: 0L))
            LiveCounter(key, counterLabel(key), (tickGains[key] ?: 0L) + localRise)
        }
        .sortedWith(compareByDescending<LiveCounter> { it.gained }.thenBy { it.key })
}

/**
 * A readable name for an RNG counter [key]: its last two segments after `rng.`, camelCase split,
 * the first capitalised and the second's humps lower-cased (`rng.fossilDye.excavations` →
 * `Fossil Dye excavations`, `rng.treasureDye.goodCatches` → `Treasure Dye good catches`). A map
 * key in capitals stays as it is (`Potions By Tier VII`); a single segment is capitalised.
 */
internal fun counterLabel(key: String): String {
    val segments = key.removePrefix(RNG_KEY_PREFIX).split(COUNTER_KEY_SEPARATOR).takeLast(LABEL_SEGMENTS)
    val group = segments.first().split(CAMEL_CASE_BOUNDARY).joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
    if (segments.size < LABEL_SEGMENTS) return group
    val name = segments.last().split(CAMEL_CASE_BOUNDARY).joinToString(" ") { word ->
        if (CAMEL_HUMP.matches(word)) word.lowercase() else word
    }
    return "$group $name"
}

/**
 * The [CurrentSession] once [detail] is the current session: null without one; [state] itself when
 * [detail] is the very detail it holds (a failed tick keeps its session, so it keeps the counters it
 * was measured against); else [detail] paired with the mod's counters [local] now, so gains up to
 * its latest snapshot never also count as a local rise.
 */
internal fun withDetail(state: CurrentSession?, detail: SessionDetail?, local: () -> Map<String, Long>): CurrentSession? =
    when {
        detail == null -> null
        state != null && state.detail === detail -> state
        else -> CurrentSession(detail, local())
    }

/**
 * The detail a refresh of the running session leaves: [held] when [fetched] is the same session in
 * the same status at the same latest snapshot (its gains are [held]'s, so [withDetail] keeps the
 * counters [held] is measured against and nothing the mod counted since drops off the HUD), else
 * [fetched].
 */
internal fun refreshedDetail(held: SessionDetail?, fetched: SessionDetail?): SessionDetail? =
    if (held != null && fetched != null && held.id == fetched.id && held.status == fetched.status && held.to == fetched.to) {
        held
    } else {
        fetched
    }
