package com.dyetracker.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/*
 * Models for the grind-session routes under `/api/v1/sessions` (PBI 89). Every route is owner
 * only: it acts on the token's player.
 */

/**
 * Request body for `POST /api/v1/sessions`: start a session on [profileId], named [profileName]
 * (`cute_name`, at most 32 characters), with optional [focusDyes] (dye ids). A null
 * [profileName] is left out of the body, not sent as `null`: the field is optional, not
 * nullable, and the client's Json encodes defaults.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SessionStartRequest(
    val profileId: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val profileName: String? = null,
    val focusDyes: List<String> = emptyList()
)

/**
 * Request body for `POST /api/v1/sessions/:id/stop` when the player left the server: end the
 * session for [reason] (`disconnected`) at [endedAt] (epoch ms, when they left), without a capture.
 */
@Serializable
data class SessionStopRequest(
    val reason: String,
    val endedAt: Long
)

/**
 * One dye the player made progress on during a session: its [work] (e.g. `1,200 skeletons`), the
 * [chance] (percent) of dropping it from that work, the raw [workCount] and its [perHour] rate.
 * [chance], [workCount] and [perHour] are null when the dye has none.
 */
@Serializable
data class SessionDyeGain(
    val dyeId: String = "",
    val name: String = "",
    val color: String = "",
    val work: String = "",
    val chance: Double? = null,
    val workCount: Double? = null,
    val perHour: Double? = null
)

/** One raw counter a session gained on, e.g. `rng.fossilDye.excavations` by 3. */
@Serializable
data class SessionCounterGain(
    val key: String = "",
    val gained: Double = 0.0
)

/**
 * A grind session: started at [startedAt] (epoch ms) on [profileId] / [profileName] with its
 * [focusDyes]. [status] is `running`, `finalizing` or `ended`; [endedAt], [endReason]
 * (`stopped`, `disconnected` or `stale`) and [settledAt] are set once it ends. [durationMs] is how
 * long it has run; [dyes] and [counters] are what it gained between the snapshots at [from] and
 * [to] (epoch ms, null without any), from [snapshotCount] snapshots.
 */
@Serializable
data class SessionDetail(
    val id: Long = 0,
    val profileId: String = "",
    val profileName: String? = null,
    val focusDyes: List<String> = emptyList(),
    val startedAt: Long = 0,
    val endedAt: Long? = null,
    val endReason: String? = null,
    val settledAt: Long? = null,
    val status: String = "",
    val durationMs: Long = 0,
    val from: Long? = null,
    val to: Long? = null,
    val snapshotCount: Int = 0,
    val dyes: List<SessionDyeGain> = emptyList(),
    val counters: List<SessionCounterGain> = emptyList()
)

/**
 * One past session in the `GET /api/v1/sessions` list: a [SessionDetail] without its gains
 * (`from`, `to`, `snapshotCount`, `dyes`, `counters`).
 */
@Serializable
data class SessionSummary(
    val id: Long = 0,
    val profileId: String = "",
    val profileName: String? = null,
    val focusDyes: List<String> = emptyList(),
    val startedAt: Long = 0,
    val endedAt: Long? = null,
    val endReason: String? = null,
    val settledAt: Long? = null,
    val status: String = "",
    val durationMs: Long = 0
)

/**
 * Response from `GET /api/v1/sessions`: a page of the player's [sessions] on every profile, newest
 * started first. [nextBefore] is the `before` for the next page, null on the last.
 */
@Serializable
data class SessionListResponse(
    val sessions: List<SessionSummary> = emptyList(),
    val nextBefore: Long? = null
)

/** Response from `GET /api/v1/sessions/current`: the running [session], or null when none is. */
@Serializable
data class CurrentSessionResponse(
    val session: SessionDetail? = null
)
