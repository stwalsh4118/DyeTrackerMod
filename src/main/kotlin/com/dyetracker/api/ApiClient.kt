package com.dyetracker.api

import com.dyetracker.DyeTrackerMod
import com.dyetracker.auth.LoginRenewer
import com.dyetracker.config.ConfigManager
import com.dyetracker.data.DyeCollection
import com.dyetracker.data.DyeRemovals
import com.dyetracker.data.PlayerRngData
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * HTTP client for communicating with the DyeTracker API.
 */
object ApiClient {
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val CONTENT_TYPE_JSON = "application/json"
    private const val AUTH_HEADER = "Authorization"

    /** Per-request timeout for the read-side GET calls. */
    private const val GET_REQUEST_TIMEOUT_SECONDS = 15L

    /** Per-request timeout for the session write calls (start, stop, tick, settle, delete). */
    private const val POST_REQUEST_TIMEOUT_SECONDS = 30L

    /** The grind-session routes (PBI 89), all owner only. */
    private const val SESSIONS_PATH = "/api/v1/sessions"

    /** How many past sessions one `GET /api/v1/sessions` page asks for. */
    private const val SESSION_LIST_LIMIT = 50

    /** The stop `reason` for a session ended because the player left the server. */
    private const val DISCONNECTED_REASON = "disconnected"

    /** An empty JSON body, for a POST that takes no fields. */
    private const val EMPTY_JSON_BODY = "{}"

    /** The message of an error response whose body isn't the API's error JSON. */
    private const val UNKNOWN_ERROR_MESSAGE = "Unknown error"

    /** The API's error codes for a link code that is unknown, used or too old. */
    private val UNUSABLE_CODE_ERRORS = setOf("LINK_CODE_NOT_FOUND", "LINK_CODE_EXPIRED")
    private const val UNUSABLE_CODE_MESSAGE = "That link code is wrong, used or too old. Get a new one on the website."

    /**
     * Result of an API call.
     */
    sealed class ApiResult<out T> {
        data class Success<T>(val data: T) : ApiResult<T>()

        /**
         * A failed call: its [message], the HTTP [statusCode] (0 for a network error) and the
         * response's `error` [code] (e.g. `SESSION_OPEN`) when the body carried one.
         */
        data class Error(val message: String, val statusCode: Int = 0, val code: String? = null) : ApiResult<Nothing>()
    }

    /** Send the JSON request [build] makes with the saved login ([LoginRenewer.sendWithLogin]), or return `null` while unlinked. */
    private fun sendWithLogin(build: () -> HttpRequest.Builder): HttpResponse<String>? =
        LoginRenewer.default.sendWithLogin(
            refused = { it.statusCode() == HttpURLConnection.HTTP_UNAUTHORIZED },
            send = { token -> sendWithToken(token, build) },
        )

    private fun sendWithToken(token: String, build: () -> HttpRequest.Builder): HttpResponse<String> {
        val request = build()
            .header("Content-Type", CONTENT_TYPE_JSON)
            .header(AUTH_HEADER, "Bearer $token")
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    /** Ask for a link code, as the website does, to renew the login with. */
    fun createLinkCode(): ApiResult<LinkCodeResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/auth/link-code"

        DyeTrackerMod.info("API: POST {}", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .POST(HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == HttpURLConnection.HTTP_OK) {
                ApiResult.Success(json.decodeFromString<LinkCodeResponse>(response.body()))
            } else {
                errorResult(response.body(), response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("link-code exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Start the verification process with a link code.
     * Returns a serverId challenge for Mojang verification.
     */
    fun startVerify(code: String): ApiResult<StartVerifyResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/auth/start-verify"
        val body = """{"code":"$code"}"""

        DyeTrackerMod.info("API: POST {}", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .timeout(Duration.ofSeconds(30))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<StartVerifyResponse>(response.body())
                DyeTrackerMod.info("API: start-verify success, received serverId")
                ApiResult.Success(data)
            } else {
                val error = linkCodeError(response.body(), response.statusCode())
                DyeTrackerMod.warn("start-verify failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("start-verify exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Complete the verification process after calling Mojang's joinServer.
     */
    fun completeVerify(code: String, username: String): ApiResult<CompleteVerifyResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/auth/complete-verify"
        val body = """{"code":"$code","username":"$username"}"""

        DyeTrackerMod.info("API: POST {} (username={})", url, username)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .timeout(Duration.ofSeconds(30))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<CompleteVerifyResponse>(response.body())
                DyeTrackerMod.info("API: complete-verify success, uuid={}", data.uuid)
                ApiResult.Success(data)
            } else {
                val error = linkCodeError(response.body(), response.statusCode())
                DyeTrackerMod.warn("complete-verify failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("complete-verify exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Verify [token] by calling /auth/me.
     * Returns user info if token is valid.
     */
    fun getMe(token: String): ApiResult<AuthMeResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/auth/me"

        DyeTrackerMod.info("API: GET {} (verifying token)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))

            val response = sendWithToken(token) { request }
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<AuthMeResponse>(response.body())
                DyeTrackerMod.info("API: Token verified for user={}", data.username)
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("Token verification failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("getMe exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Sync RNG data to the backend.
     * Requires authentication.
     */
    fun syncRngData(data: PlayerRngData): ApiResult<SyncRngDataResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/rng-data"

        // Build the request body using proper JSON encoding
        val requestBody = SyncRngDataRequest(
            mineshaftPity = data.mineshaftPity,
            archfiendDye = data.archfiendDye,
            copperDye = data.copperDye,
            nyanzaDye = data.nyanzaDye,
            treasureDye = data.treasureDye,
            fossilDye = data.fossilDye,
            darkPurpleDye = data.darkPurpleDye,
            hollyDye = data.hollyDye,
            mochaDye = data.mochaDye,
            modTimestamp = System.currentTimeMillis()
        )
        val body = json.encodeToString(requestBody)

        DyeTrackerMod.info("API: POST {} (syncing RNG data)", url)

        return try {
            val response = sendWithLogin {
                HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
            }
            if (response == null) {
                DyeTrackerMod.warn("syncRngData: No auth token available")
                return ApiResult.Error("Not authenticated", 401)
            }
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val responseData = json.decodeFromString<SyncRngDataResponse>(response.body())
                DyeTrackerMod.info("API: syncRngData success, updatedAt={}", responseData.updatedAt)
                ApiResult.Success(responseData)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("syncRngData failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("syncRngData exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Sync dye collection to the backend, deleting the rows of [removals].
     * Requires authentication.
     */
    fun syncDyeCollection(
        collection: DyeCollection,
        removals: DyeRemovals?
    ): ApiResult<SyncDyeCollectionResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/dye-collection"

        val requestBody = SyncDyeCollectionRequest(
            profileId = collection.profileId,
            dyes = collection.dyes,
            removedDyeIds = removals?.dyeIds?.toList().orEmpty(),
            removalProfileId = removals?.profileId,
            modTimestamp = collection.lastUpdated
        )
        val body = json.encodeToString(requestBody)

        DyeTrackerMod.info("API: POST {} (syncing dye collection, {} dyes)", url, collection.dyes.size)

        return try {
            val response = sendWithLogin {
                HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
            }
            if (response == null) {
                DyeTrackerMod.warn("syncDyeCollection: No auth token available")
                return ApiResult.Error("Not authenticated", 401)
            }
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val responseData = json.decodeFromString<SyncDyeCollectionResponse>(response.body())
                DyeTrackerMod.info("API: syncDyeCollection success, syncedCount={}", responseData.syncedCount)
                ApiResult.Success(responseData)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("syncDyeCollection failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("syncDyeCollection exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Push the Vincent rotation captured from the "Dyes" screen to `POST /api/v1/rotation`.
     * Requires authentication. Never throws — returns [ApiResult.Error] on non-200 / network
     * failure.
     */
    fun pushRotation(request: RotationPushRequest): ApiResult<RotationPushResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/rotation"
        val body = json.encodeToString(request)

        DyeTrackerMod.info(
            "API: POST {} (pushing rotation, year={}, {} dyes)",
            url,
            request.skyblockYear,
            request.dyeIds.size,
        )

        return try {
            val response = sendWithLogin {
                HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
            }
            if (response == null) {
                DyeTrackerMod.warn("pushRotation: No auth token available")
                return ApiResult.Error("Not authenticated", 401)
            }
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val responseData = json.decodeFromString<RotationPushResponse>(response.body())
                DyeTrackerMod.info("API: pushRotation success, stored={}", responseData.stored)
                ApiResult.Success(responseData)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("pushRotation failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("pushRotation exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Fetch per-dye progress for a profile from the public
     * `GET /api/v1/player/:username/profile/:profileId/dyes` endpoint. No auth required: the
     * backend resolves the username to a UUID and applies that account's saved stats + mod RNG
     * overrides server-side, so a plain GET returns the linked player's own verified progress.
     * Never throws — returns [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchDyeProgress(username: String, profileId: String): ApiResult<DyeProgressResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/player/" +
            "${encodePathSegment(username)}/profile/${encodePathSegment(profileId)}/dyes"

        DyeTrackerMod.info("API: GET {} (fetching dye progress)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<DyeProgressResponse>(response.body())
                DyeTrackerMod.info("API: fetchDyeProgress success, {} dye(s) for profile={}", data.dyes.size, profileId)
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("fetchDyeProgress failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("fetchDyeProgress exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Fetch the dyes a player owns on one profile from the public
     * `GET /api/v1/player/:username/collection?profileId=…` endpoint. No auth required. Only
     * linked players who synced from Vincent's Dye Guide have rows; everyone else gets an empty
     * list. Never throws — returns [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchCollection(username: String, profileId: String): ApiResult<CollectionResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/player/${encodePathSegment(username)}/collection" +
            "?profileId=${URLEncoder.encode(profileId, StandardCharsets.UTF_8)}"

        DyeTrackerMod.info("API: GET {} (fetching collection)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<CollectionResponse>(response.body())
                DyeTrackerMod.info("API: fetchCollection success, {} dye(s) for profile={}", data.dyes.size, profileId)
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("fetchCollection failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("fetchCollection exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Fetch every achievement with the player's state on one profile from the public
     * `GET /api/v1/player/:username/achievements?profileId=…` endpoint. No auth required. Never
     * throws — returns [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchAchievements(username: String, profileId: String): ApiResult<AchievementsResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/player/${encodePathSegment(username)}/achievements" +
            "?profileId=${URLEncoder.encode(profileId, StandardCharsets.UTF_8)}"

        DyeTrackerMod.info("API: GET {} (fetching achievements)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<AchievementsResponse>(response.body())
                DyeTrackerMod.info(
                    "API: fetchAchievements success, {} achievement(s) for profile={}",
                    data.achievements.size,
                    profileId,
                )
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("fetchAchievements failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("fetchAchievements exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Fetch what the player gained on one profile over [period] (`1h`, `24h`, `7d` or `30d`) from
     * the public `GET /api/v1/player/:username/profile/:profileId/history?period=…` endpoint. No
     * auth required. Never throws — returns [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchHistory(username: String, profileId: String, period: String): ApiResult<HistoryResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/player/${encodePathSegment(username)}/profile/" +
            "${encodePathSegment(profileId)}/history?period=${URLEncoder.encode(period, StandardCharsets.UTF_8)}"

        DyeTrackerMod.info("API: GET {} (fetching history)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<HistoryResponse>(response.body())
                DyeTrackerMod.info(
                    "API: fetchHistory success, {} dye(s) for profile={} period={}",
                    data.dyes.size,
                    profileId,
                    period,
                )
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("fetchHistory failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("fetchHistory exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Fetch one dye's work per time slice on one profile over [period] (`1h`, `24h`, `7d` or
     * `30d`) from the public
     * `GET /api/v1/player/:username/profile/:profileId/history/dye/:dyeId?period=…` endpoint. No
     * auth required. Never throws — returns [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchHistoryDyeSeries(
        username: String,
        profileId: String,
        dyeId: String,
        period: String,
    ): ApiResult<HistoryDyeSeriesResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/player/${encodePathSegment(username)}/profile/" +
            "${encodePathSegment(profileId)}/history/dye/${encodePathSegment(dyeId)}" +
            "?period=${URLEncoder.encode(period, StandardCharsets.UTF_8)}"

        DyeTrackerMod.info("API: GET {} (fetching history series)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<HistoryDyeSeriesResponse>(response.body())
                DyeTrackerMod.info(
                    "API: fetchHistoryDyeSeries success, {} bucket(s) for profile={} dye={} period={}",
                    data.buckets.size,
                    profileId,
                    dyeId,
                    period,
                )
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("fetchHistoryDyeSeries failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("fetchHistoryDyeSeries exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Fetch a player's SkyBlock profiles from the public `GET /api/v1/player/:username`
     * endpoint, used to resolve a typed profile `cute_name` to the `profileId` the dyes
     * endpoint requires. No auth required. Never throws — returns [ApiResult.Error] on
     * non-200 / network failure.
     */
    fun fetchProfiles(username: String): ApiResult<PlayerProfilesResponse> {
        val url = "${ConfigManager.config.apiUrl}/api/v1/player/${encodePathSegment(username)}"

        DyeTrackerMod.info("API: GET {} (fetching profiles)", url)

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", CONTENT_TYPE_JSON)
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == 200) {
                val data = json.decodeFromString<PlayerProfilesResponse>(response.body())
                DyeTrackerMod.info("API: fetchProfiles success, {} profile(s) for user={}", data.profiles.size, data.username)
                ApiResult.Success(data)
            } else {
                val error = parseError(response.body())
                DyeTrackerMod.warn("fetchProfiles failed: {} ({})", error, response.statusCode())
                ApiResult.Error(error, response.statusCode())
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("fetchProfiles exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * Start a grind session with `POST /api/v1/sessions` (201 → the new session). Requires
     * authentication. A 409 with code `SESSION_OPEN` means one is already running. Never throws —
     * returns [ApiResult.Error] on another status / network failure.
     */
    fun startSession(request: SessionStartRequest): ApiResult<SessionDetail> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH"

        DyeTrackerMod.info(
            "API: POST {} (starting session, profile={}, {} focus dye(s))",
            url,
            request.profileId,
            request.focusDyes.size,
        )

        return sendAuthed("startSession", HttpURLConnection.HTTP_CREATED) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .POST(HttpRequest.BodyPublishers.ofString(json.encodeToString(request)))
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * Fetch the player's running grind session from `GET /api/v1/sessions/current` (its `session`
     * is null when none is running). Requires authentication. Never throws — returns
     * [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchCurrentSession(): ApiResult<CurrentSessionResponse> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/current"

        DyeTrackerMod.info("API: GET {} (fetching current session)", url)

        return sendAuthed("fetchCurrentSession", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * End grind session [id] with `POST /api/v1/sessions/:id/stop` (200 → the ended session).
     * Requires authentication. A 404 `SESSION_NOT_FOUND` or 409 `SESSION_ENDED` means it is
     * already gone. Never throws — returns [ApiResult.Error] on another status / network failure.
     */
    fun stopSession(id: Long): ApiResult<SessionDetail> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/$id/stop"

        DyeTrackerMod.info("API: POST {} (stopping session)", url)

        return sendAuthed("stopSession", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .POST(HttpRequest.BodyPublishers.ofString(EMPTY_JSON_BODY))
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * Tick running grind session [id] with `POST /api/v1/sessions/:id/tick` (200 → the session,
     * with a new capture unless the last was under 4 minutes ago). Requires authentication. A 404
     * `SESSION_NOT_FOUND` or 409 `SESSION_ENDED` means it no longer runs. Never throws — returns
     * [ApiResult.Error] on another status / network failure.
     */
    fun tickSession(id: Long): ApiResult<SessionDetail> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/$id/tick"

        DyeTrackerMod.info("API: POST {} (ticking session)", url)

        return sendAuthed("tickSession", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .POST(HttpRequest.BodyPublishers.ofString(EMPTY_JSON_BODY))
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * End grind session [id] because the player left the server, with `POST
     * /api/v1/sessions/:id/stop` and `{ "reason": "disconnected", "endedAt": endedAtMs }` (200 →
     * the ended session, no capture). Requires authentication. A 404 `SESSION_NOT_FOUND` or 409
     * `SESSION_ENDED` means it is already gone. Never throws — returns [ApiResult.Error] on
     * another status / network failure.
     */
    fun stopSessionDisconnected(id: Long, endedAtMs: Long): ApiResult<SessionDetail> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/$id/stop"
        val body = json.encodeToString(SessionStopRequest(DISCONNECTED_REASON, endedAtMs))

        DyeTrackerMod.info("API: POST {} (stopping disconnected session, endedAt={})", url, endedAtMs)

        return sendAuthed("stopSessionDisconnected", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * Settle stopped grind session [id] with `POST /api/v1/sessions/:id/settle` (200 → the ended
     * session, with its final capture). Requires authentication. A 409 `SESSION_NOT_SETTLEABLE`
     * means it isn't finalizing. Never throws — returns [ApiResult.Error] on another status /
     * network failure.
     */
    fun settleSession(id: Long): ApiResult<SessionDetail> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/$id/settle"

        DyeTrackerMod.info("API: POST {} (settling session)", url)

        return sendAuthed("settleSession", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .POST(HttpRequest.BodyPublishers.ofString(EMPTY_JSON_BODY))
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * Fetch a page of the player's past grind sessions from `GET /api/v1/sessions?limit=50`, newest
     * started first, only those started before [before] when given (the last page's
     * [SessionListResponse.nextBefore]). Requires authentication. Never throws — returns
     * [ApiResult.Error] on non-200 / network failure.
     */
    fun fetchSessions(before: Long?): ApiResult<SessionListResponse> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH?limit=$SESSION_LIST_LIMIT" +
            (before?.let { "&before=$it" } ?: "")

        DyeTrackerMod.info("API: GET {} (fetching sessions)", url)

        return sendAuthed("fetchSessions", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * Fetch grind session [id] with its gains from `GET /api/v1/sessions/:id`. Requires
     * authentication. A 404 `SESSION_NOT_FOUND` means it isn't the player's (or is gone). Never
     * throws — returns [ApiResult.Error] on another status / network failure.
     */
    fun fetchSession(id: Long): ApiResult<SessionDetail> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/$id"

        DyeTrackerMod.info("API: GET {} (fetching session)", url)

        return sendAuthed("fetchSession", HttpURLConnection.HTTP_OK) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .timeout(Duration.ofSeconds(GET_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /**
     * Delete grind session [id] with `DELETE /api/v1/sessions/:id` (204, no body). Requires
     * authentication. A 404 means it is already gone. Never throws — returns [ApiResult.Error] on
     * another status / network failure.
     */
    fun deleteSession(id: Long): ApiResult<Unit> {
        val url = "${ConfigManager.config.apiUrl}$SESSIONS_PATH/$id"

        DyeTrackerMod.info("API: DELETE {} (deleting session)", url)

        return sendAuthedDecoding("deleteSession", HttpURLConnection.HTTP_NO_CONTENT, decode = {}) {
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .DELETE()
                .timeout(Duration.ofSeconds(POST_REQUEST_TIMEOUT_SECONDS))
        }
    }

    /** [sendAuthedDecoding] with a [successStatus] body decoded as [T]. */
    private inline fun <reified T> sendAuthed(
        label: String,
        successStatus: Int,
        noinline build: () -> HttpRequest.Builder,
    ): ApiResult<T> = sendAuthedDecoding(label, successStatus, { json.decodeFromString<T>(it) }, build)

    /**
     * Send the authenticated JSON request [build] makes and [decode] a [successStatus] body.
     * No token → `Error("Not authenticated", 401)` without a request; another status →
     * [errorResult]; a network failure → `Error("Network error: …")`. [label] names the call in
     * the log.
     */
    private fun <T> sendAuthedDecoding(
        label: String,
        successStatus: Int,
        decode: (String) -> T,
        build: () -> HttpRequest.Builder,
    ): ApiResult<T> {
        return try {
            val response = sendWithLogin(build)
            if (response == null) {
                DyeTrackerMod.warn("{}: No auth token available", label)
                return ApiResult.Error("Not authenticated", 401)
            }
            DyeTrackerMod.info("API: Response status={}", response.statusCode())

            if (response.statusCode() == successStatus) {
                val data = decode(response.body())
                DyeTrackerMod.info("API: {} success", label)
                ApiResult.Success(data)
            } else {
                val error = errorResult(response.body(), response.statusCode())
                DyeTrackerMod.warn("{} failed: {} ({}, {})", label, error.message, error.statusCode, error.code)
                error
            }
        } catch (e: Exception) {
            DyeTrackerMod.error("$label exception", e)
            ApiResult.Error("Network error: ${e.message}")
        }
    }

    /**
     * The [ApiResult.Error] for a non-success response: the error JSON's `message` and `error`
     * code, or [UNKNOWN_ERROR_MESSAGE] and no code when [body] isn't the API's error JSON.
     */
    internal fun errorResult(body: String, statusCode: Int): ApiResult.Error {
        val error = decodeError(body)
        return ApiResult.Error(error?.message ?: UNKNOWN_ERROR_MESSAGE, statusCode, error?.error)
    }

    /**
     * URL-encode a single path segment. [URLEncoder] targets query strings (space → `+`), so
     * `+` is rewritten to `%20` for correct path-segment semantics.
     */
    private fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20")

    /**
     * The message for a failed link-code step. A code the server doesn't take gets our own words:
     * the server's repeat the code, and this message is logged ([UNUSABLE_CODE_ERRORS]).
     */
    internal fun linkCodeError(body: String, statusCode: Int): String {
        val error = errorResult(body, statusCode)
        return if (error.code in UNUSABLE_CODE_ERRORS) UNUSABLE_CODE_MESSAGE else error.message
    }

    private fun parseError(body: String): String = decodeError(body)?.message ?: UNKNOWN_ERROR_MESSAGE

    /** [body] as the API's error JSON, or `null` when it isn't one. */
    private fun decodeError(body: String): ApiErrorResponse? {
        return try {
            json.decodeFromString<ApiErrorResponse>(body)
        } catch (e: Exception) {
            null
        }
    }
}
