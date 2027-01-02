package com.jtn.opentaskmanager.data

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

const val PROCESS_REQUEST_LIMIT = 400

class KeyRefusedException : Exception("Your Mac refused the companion key. Re-scan the QR code in OpenTaskManager Settings.")
class ControlsDisabledException(message: String) : Exception(message)
class ApiException(val statusCode: Int, message: String) : Exception(message)

/**
 * Client for the OpenTaskManager Mac companion API (`/api/v1/`). Android permits HTTPS only.
 */
class CompanionApi(
    private val baseUrl: String,
    private val token: String,
    private val client: OkHttpClient,
) : CompanionClient {
    private val json: Json = SHARED_JSON

    suspend fun ping(): CompanionPing = get("/api/v1/ping")

    override suspend fun overview(): CompanionOverview = get("/api/v1/overview")

    override suspend fun processes(
        sort: String,
        query: String,
        includeSystem: Boolean,
        limit: Int,
    ): CompanionProcessList {
        val url = "${baseUrl.trimEnd('/')}/api/v1/processes".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("includeSystem", includeSystem.toString())
            .apply { if (query.isNotBlank()) addQueryParameter("q", query.trim()) }
            .build()
        return executeGet(url.toString())
    }

    override suspend fun sensors(): CompanionSensorList = get("/api/v1/sensors")

    override suspend fun system(): CompanionSystemSummary = get("/api/v1/system")

    override suspend fun benchmarks(): CompanionBenchmarkSummary = get("/api/v1/benchmarks")

    override suspend fun history(range: String): CompanionFlightHistory {
        val url = "${baseUrl.trimEnd('/')}/api/v1/history".toHttpUrl().newBuilder()
            .addQueryParameter("range", range)
            .build()
        return executeGet(url.toString())
    }

    override suspend fun health(): CompanionDataSourceHealth = get("/api/v1/health")

    override suspend fun setPaused(paused: Boolean): CompanionActionResponse = post(
        path = "/api/v1/monitor/pause",
        body = CompanionPauseRequest(paused = paused),
    )

    override suspend fun processAction(
        pid: Int,
        startTimeMs: Long?,
        action: String,
    ): CompanionActionResponse = post(
        path = "/api/v1/processes/action",
        body = CompanionProcessActionRequest(pid = pid, startTimeMs = startTimeMs, action = action),
    )

    override suspend fun sampleProcess(
        pid: Int,
        startTimeMs: Long?,
        durationSeconds: Int,
    ): CompanionSampleProcessResponse = post(
        path = "/api/v1/processes/sample",
        body = CompanionSampleProcessRequest(pid = pid, startTimeMs = startTimeMs, durationSeconds = durationSeconds),
    )

    override suspend fun benchmarkAction(kind: String, action: String): CompanionActionResponse = post(
        path = "/api/v1/benchmarks",
        body = CompanionBenchmarkRequest(kind = kind, action = action),
    )

    private suspend inline fun <reified T> get(path: String): T =
        executeGet("${baseUrl.trimEnd('/')}$path")

    private suspend inline fun <reified T> executeGet(url: String): T =
        execute(Request.Builder().url(url).get())

    private suspend inline fun <reified Req, reified Res> post(path: String, body: Req): Res = execute(
        Request.Builder()
            .url("${baseUrl.trimEnd('/')}$path")
            .post(json.encodeToString(body).toRequestBody(JSON_MEDIA_TYPE)),
    )

    private suspend inline fun <reified T> execute(request: Request.Builder): T = withContext(Dispatchers.IO) {
        val reply = client.newCall(request.header("Authorization", "Bearer $token").build()).await()
        if (reply.code in 200..299) return@withContext json.decodeFromString(reply.body)
        val parsedError = runCatching { json.decodeFromString<CompanionActionResponse>(reply.body).message }.getOrNull()
        val message = parsedError?.takeIf { it.isNotBlank() } ?: "Request failed (HTTP ${reply.code})."
        throw when (reply.code) {
            401 -> KeyRefusedException()
            403 -> ControlsDisabledException(message)
            else -> ApiException(reply.code, message)
        }
    }

    private class Reply(val code: Int, val body: String)

    /** Cancelling the coroutine ends the request at once instead of leaving it to time out. */
    private suspend fun Call.await(): Reply = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                val reply = try {
                    response.use { Reply(it.code, it.body.string()) }
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(reply)
            }

            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        })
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

        /** [configure] changes the client for these requests alone. */
        fun fromSettings(
            settings: MacConnectionSettings,
            timeoutSeconds: Long = 12,
            configure: ((OkHttpClient.Builder) -> OkHttpClient.Builder)? = null,
        ): CompanionApi {
            val shared = cachedClient(settings.certSha256, timeoutSeconds = timeoutSeconds)
            val client = configure?.invoke(shared.newBuilder())?.build() ?: shared
            return CompanionApi(settings.baseUrl, settings.token, client)
        }

        /** Connections stay on the network they were made on, so a change of network leaves dead ones. */
        fun dropIdleConnections() = clientCache.values.forEach { it.connectionPool.evictAll() }
    }
}
