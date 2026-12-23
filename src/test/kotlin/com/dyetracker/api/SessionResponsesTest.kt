package com.dyetracker.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * JSON coverage for the grind-session models (89-7). Mirrors the `ApiClient` Json config
 * (`ignoreUnknownKeys = true`, `encodeDefaults = true`): [SessionDetail] decodes the contract's
 * sample, its nulls and unknown keys, and [SessionStartRequest] leaves out a missing
 * `profileName` rather than sending `null`. Also covers [ApiClient.errorResult], which keeps the
 * response's `error` code, and (89-11) the past-sessions list, [SessionListResponse], with its
 * [SessionSummary] rows and `nextBefore` cursor.
 */
class SessionResponsesTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val sample = """
        {
          "id": 12, "profileId": "p1", "profileName": "Apple", "focusDyes": ["bone"],
          "startedAt": 1761800000000, "endedAt": null, "endReason": null, "settledAt": null,
          "status": "running", "durationMs": 61000,
          "from": 1761799990000, "to": 1761800050000, "snapshotCount": 2,
          "dyes": [{ "dyeId": "bone", "name": "Bone Dye", "color": "#e3dac9", "work": "1,200 skeletons",
                     "chance": 0.0004, "workCount": 1200, "perHour": 2400.0 }],
          "counters": [{ "key": "rng.fossilDye.excavations", "gained": 3 }]
        }
    """.trimIndent()

    @Test
    fun `decodes the contract sample`() {
        val detail = json.decodeFromString<SessionDetail>(sample)

        assertEquals(
            SessionDetail(
                id = 12,
                profileId = "p1",
                profileName = "Apple",
                focusDyes = listOf("bone"),
                startedAt = 1_761_800_000_000L,
                endedAt = null,
                endReason = null,
                settledAt = null,
                status = "running",
                durationMs = 61_000L,
                from = 1_761_799_990_000L,
                to = 1_761_800_050_000L,
                snapshotCount = 2,
                dyes = listOf(
                    SessionDyeGain("bone", "Bone Dye", "#e3dac9", "1,200 skeletons", 0.0004, 1200.0, 2400.0),
                ),
                counters = listOf(SessionCounterGain("rng.fossilDye.excavations", 3.0)),
            ),
            detail,
        )
    }

    @Test
    fun `decodes an ended session with its end fields set`() {
        val body = """
            {"id":7,"profileId":"p1","profileName":"Apple","focusDyes":[],"startedAt":1,"endedAt":2,
             "endReason":"stopped","settledAt":3,"status":"ended","durationMs":1,"from":1,"to":2,
             "snapshotCount":2,"dyes":[],"counters":[]}
        """.trimIndent()

        val detail = json.decodeFromString<SessionDetail>(body)

        assertEquals(2L, detail.endedAt)
        assertEquals("stopped", detail.endReason)
        assertEquals(3L, detail.settledAt)
        assertEquals("ended", detail.status)
    }

    @Test
    fun `decodes the nullable fields as null`() {
        val body = """
            {"id":12,"profileId":"p1","profileName":null,"focusDyes":[],"startedAt":1761800000000,
             "endedAt":null,"endReason":null,"settledAt":null,"status":"running","durationMs":0,
             "from":null,"to":null,"snapshotCount":0,
             "dyes":[{"dyeId":"livid","name":"Livid Dye","color":"#c0c0c0","work":"3 completions",
                      "chance":null,"workCount":null,"perHour":null}],
             "counters":[]}
        """.trimIndent()

        val detail = json.decodeFromString<SessionDetail>(body)

        assertNull(detail.profileName)
        assertNull(detail.from)
        assertNull(detail.to)
        assertEquals(
            listOf(SessionDyeGain("livid", "Livid Dye", "#c0c0c0", "3 completions", null, null, null)),
            detail.dyes,
        )
    }

    @Test
    fun `ignores unknown keys`() {
        val body = """
            {"id":12,"profileId":"p1","status":"running","durationMs":0,"uuid":"u1","extra":{"a":1},
             "dyes":[{"dyeId":"bone","name":"Bone Dye","work":"1 skeleton","bonus":true}],
             "counters":[{"key":"k","gained":1,"unit":"x"}]}
        """.trimIndent()

        val detail = json.decodeFromString<SessionDetail>(body)

        assertEquals(12L, detail.id)
        assertEquals("bone", detail.dyes.single().dyeId)
        assertEquals("k", detail.counters.single().key)
    }

    @Test
    fun `decodes the current-session response with and without a session`() {
        val running = json.decodeFromString<CurrentSessionResponse>("""{"session":$sample}""")
        val none = json.decodeFromString<CurrentSessionResponse>("""{"session":null}""")

        assertEquals(12L, running.session?.id)
        assertNull(none.session)
    }

    @Test
    fun `start request encodes the profile name and focus dyes`() {
        val request = SessionStartRequest("p1", "Apple", listOf("bone", "carmine"))

        val encoded: JsonObject = json.parseToJsonElement(json.encodeToString(request)).jsonObject

        val expected = buildJsonObject {
            put("profileId", "p1")
            put("profileName", "Apple")
            putJsonArray("focusDyes") {
                add("bone")
                add("carmine")
            }
        }
        assertEquals(expected, encoded)
    }

    @Test
    fun `start request leaves out a missing profile name`() {
        val request = SessionStartRequest("p1", null, emptyList())

        val encoded: JsonObject = json.parseToJsonElement(json.encodeToString(request)).jsonObject

        val expected = buildJsonObject {
            put("profileId", "p1")
            putJsonArray("focusDyes") {}
        }
        assertEquals(expected, encoded)
    }

    @Test
    fun `disconnected stop request encodes the reason and end time`() {
        val request = SessionStopRequest("disconnected", 1_700_000_000_000)

        val encoded: JsonObject = json.parseToJsonElement(json.encodeToString(request)).jsonObject

        val expected = buildJsonObject {
            put("reason", "disconnected")
            put("endedAt", 1_700_000_000_000)
        }
        assertEquals(expected, encoded)
    }

    @Test
    fun `error result keeps the status code and the error code`() {
        val body = """{"error":"SESSION_OPEN","message":"A session is already running","status":409}"""

        assertEquals(
            ApiClient.ApiResult.Error("A session is already running", 409, "SESSION_OPEN"),
            ApiClient.errorResult(body, 409),
        )
    }

    @Test
    fun `error result without an error body has no code`() {
        assertEquals(
            ApiClient.ApiResult.Error("Unknown error", 502, null),
            ApiClient.errorResult("<html>Bad Gateway</html>", 502),
        )
    }

    @Test
    fun `decodes a list page with its next cursor`() {
        val body = """
            {"sessions":[
               {"id":12,"profileId":"p1","profileName":"Apple","focusDyes":["bone","fossil"],
                "startedAt":1761800000000,"endedAt":1761803900000,"endReason":"stopped","settledAt":null,
                "status":"finalizing","durationMs":3900000},
               {"id":11,"profileId":"p2","profileName":null,"focusDyes":[],
                "startedAt":1761700000000,"endedAt":1761701000000,"endReason":"disconnected",
                "settledAt":1761701300000,"status":"ended","durationMs":1000000}
             ],
             "nextBefore":1761700000000}
        """.trimIndent()

        val page = json.decodeFromString<SessionListResponse>(body)

        assertEquals(
            SessionListResponse(
                sessions = listOf(
                    SessionSummary(
                        id = 12,
                        profileId = "p1",
                        profileName = "Apple",
                        focusDyes = listOf("bone", "fossil"),
                        startedAt = 1_761_800_000_000L,
                        endedAt = 1_761_803_900_000L,
                        endReason = "stopped",
                        settledAt = null,
                        status = "finalizing",
                        durationMs = 3_900_000L,
                    ),
                    SessionSummary(
                        id = 11,
                        profileId = "p2",
                        profileName = null,
                        focusDyes = emptyList(),
                        startedAt = 1_761_700_000_000L,
                        endedAt = 1_761_701_000_000L,
                        endReason = "disconnected",
                        settledAt = 1_761_701_300_000L,
                        status = "ended",
                        durationMs = 1_000_000L,
                    ),
                ),
                nextBefore = 1_761_700_000_000L,
            ),
            page,
        )
    }

    @Test
    fun `decodes the last list page with a null cursor`() {
        val page = json.decodeFromString<SessionListResponse>("""{"sessions":[],"nextBefore":null}""")

        assertEquals(emptyList(), page.sessions)
        assertNull(page.nextBefore)
    }

    @Test
    fun `list rows ignore unknown keys`() {
        val body = """{"sessions":[{"id":3,"status":"ended","uuid":"u1","dyes":[]}],"nextBefore":null,"extra":1}"""

        val page = json.decodeFromString<SessionListResponse>(body)

        assertEquals(3L, page.sessions.single().id)
        assertEquals("ended", page.sessions.single().status)
    }
}
