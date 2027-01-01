package com.jtn.opentaskmanager.data

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

const val PROCESS_REQUEST_LIMIT = 400

class KeyRefusedException : Exception("Your Mac refused the companion key. Re-scan the QR code in OpenTaskManager Settings.")
class ControlsDisabledException(message: String) : Exception(message)
class ApiException(val statusCode: Int, message: String) : Exception(message)

/**
 * HTTP/HTTPS client for the OpenTaskManager Mac companion API (`/api/v1/`).
 */
class CompanionApi(
    private val baseUrl: String,
    private val token: String,
    private val client: OkHttpClient,
) {
    private val json: Json = SHARED_JSON

    suspend fun ping(): CompanionPing = get("/api/v1/ping")

    suspend fun overview(): CompanionOverview = get("/api/v1/overview")

    suspend fun processes(
        sort: String = "cpu",
        query: String = "",
        includeSystem: Boolean = true,
        limit: Int = PROCESS_REQUEST_LIMIT,
    ): CompanionProcessList {
        val url = "${baseUrl.trimEnd('/')}/api/v1/processes".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("includeSystem", includeSystem.toString())
            .apply { if (query.isNotBlank()) addQueryParameter("q", query.trim()) }
            .build()
        return executeGet(url.toString())
    }

    suspend fun sensors(): CompanionSensorList = get("/api/v1/sensors")

    suspend fun system(): CompanionSystemSummary = get("/api/v1/system")

    suspend fun benchmarks(): CompanionBenchmarkSummary = get("/api/v1/benchmarks")

    suspend fun history(range: String = "1h"): CompanionFlightHistory {
        val url = "${baseUrl.trimEnd('/')}/api/v1/history".toHttpUrl().newBuilder()
            .addQueryParameter("range", range)
            .build()
        return executeGet(url.toString())
    }

    suspend fun health(): CompanionDataSourceHealth = get("/api/v1/health")

    suspend fun setPaused(paused: Boolean): CompanionActionResponse = post(
        path = "/api/v1/monitor/pause",
        body = CompanionPauseRequest(paused = paused),
    )

    suspend fun processAction(
        pid: Int,
        startTimeMs: Long?,
        action: String,
    ): CompanionActionResponse = post(
        path = "/api/v1/processes/action",
        body = CompanionProcessActionRequest(pid = pid, startTimeMs = startTimeMs, action = action),
    )

    suspend fun sampleProcess(
        pid: Int,
        startTimeMs: Long?,
        durationSeconds: Int = 2,
    ): CompanionSampleProcessResponse = post(
        path = "/api/v1/processes/sample",
        body = CompanionSampleProcessRequest(pid = pid, startTimeMs = startTimeMs, durationSeconds = durationSeconds),
    )

    suspend fun benchmarkAction(kind: String, action: String): CompanionActionResponse = post(
        path = "/api/v1/benchmarks",
        body = CompanionBenchmarkRequest(kind = kind, action = action),
    )

    private suspend inline fun <reified T> get(path: String): T =
        executeGet("${baseUrl.trimEnd('/')}$path")

    private suspend inline fun <reified T> executeGet(url: String): T = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        execute(request)
    }

    private suspend inline fun <reified Req, reified Res> post(path: String, body: Req): Res = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(body).toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}$path")
            .header("Authorization", "Bearer $token")
            .post(payload)
            .build()
        execute(request)
    }

    private inline fun <reified T> execute(request: Request): T {
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (response.isSuccessful) {
                return json.decodeFromString(raw)
            }
            val parsedError = runCatching { json.decodeFromString<CompanionActionResponse>(raw).message }.getOrNull()
            val message = parsedError?.takeIf { it.isNotBlank() } ?: "Request failed (HTTP ${response.code})."
            when (response.code) {
                401 -> throw KeyRefusedException()
                403 -> throw ControlsDisabledException(message)
                else -> throw ApiException(response.code, message)
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SHARED_JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        private const val MAX_CACHED_CLIENTS = 16

        private data class ClientCacheKey(
            val normalizedCertSha256: String,
            val timeoutSeconds: Long,
        )

        private val clientCache = ConcurrentHashMap<ClientCacheKey, OkHttpClient>()

        private fun cachedClient(certSha256: String, timeoutSeconds: Long): OkHttpClient {
            val normalizedPin = certSha256.trim().lowercase().replace(":", "")
            val key = ClientCacheKey(normalizedPin, timeoutSeconds)
            clientCache[key]?.let { return it }
            if (clientCache.size >= MAX_CACHED_CLIENTS) {
                clientCache.clear()
            }
            return clientCache.computeIfAbsent(key) {
                TlsPinning.clientForPinnedFingerprint(
                    pinnedSha256Hex = normalizedPin.ifEmpty { null },
                    timeoutSeconds = timeoutSeconds,
                )
            }
        }

        fun fromSettings(settings: MacConnectionSettings, timeoutSeconds: Long = 12): CompanionApi {
            val client = cachedClient(settings.certSha256, timeoutSeconds = timeoutSeconds)
            return CompanionApi(settings.baseUrl, settings.token, client)
        }
    }
}
