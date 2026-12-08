package app.wary.data.net

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(
    val kind: Kind,
    val httpCode: Int? = null,
    message: String,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null,
    val body: String? = null,
) : Exception(message, cause) {
    enum class Kind { OFFLINE, TIMEOUT, NOT_FOUND, RATE_LIMITED, SERVER, BAD_RESPONSE, CLIENT, NOT_CONFIGURED }

    val userMessage: String
        get() = when (kind) {
            Kind.OFFLINE -> "You seem to be offline. Check your connection and try again."
            Kind.TIMEOUT -> "The data source took too long to answer. Try again in a moment."
            Kind.NOT_FOUND -> "No data found for this address."
            Kind.RATE_LIMITED -> "Too many requests right now. Try again in a minute."
            Kind.SERVER -> "The data source is having trouble (HTTP ${httpCode ?: "error"}). Try again shortly."
            Kind.BAD_RESPONSE -> "The data source sent an unexpected answer."
            Kind.CLIENT -> "The request was rejected (HTTP ${httpCode ?: "error"})."
            Kind.NOT_CONFIGURED -> "This build has no data proxy configured."
        }
}

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    encodeDefaults = true
}

private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
private val PROXY_ERROR = Regex("""^\s*\{\s*"error"\s*:\s*"([a-z_]+)""")

class Http(val client: OkHttpClient) {
    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonElement {
        val request = Request.Builder().url(url).get().apply {
            header("Accept", "application/json")
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        return execute(request)
    }

    suspend fun postJson(url: String, body: String, headers: Map<String, String> = emptyMap()): JsonElement {
        val request = Request.Builder().url(url).post(body.toRequestBody(JSON_MEDIA)).apply {
            header("Accept", "application/json")
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        return execute(request)
    }

    private suspend fun execute(request: Request): JsonElement {
        val response = try {
            client.newCall(request).await()
        } catch (e: UnknownHostException) {
            throw ApiException(ApiException.Kind.OFFLINE, message = "Unknown host ${request.url.host}", cause = e)
        } catch (e: InterruptedIOException) {
            throw ApiException(ApiException.Kind.TIMEOUT, message = "Timed out: ${request.url.encodedPath}", cause = e)
        } catch (e: IOException) {
            throw ApiException(ApiException.Kind.OFFLINE, message = e.message ?: "Network error", cause = e)
        }
        response.use { res ->
            val text = try {
                res.body.string()
            } catch (e: IOException) {
                throw ApiException(ApiException.Kind.OFFLINE, res.code, e.message ?: "Read failed", cause = e)
            }
            if (!res.isSuccessful) {
                val proxyCode = PROXY_ERROR.find(text)?.groupValues?.get(1)
                if (proxyCode == "app_not_allowed" || proxyCode == "proxy_misconfigured") {
                    throw ApiException(ApiException.Kind.NOT_CONFIGURED, res.code, "Proxy rejected the app ($proxyCode)")
                }
                val kind = when {
                    proxyCode == "not_found" || proxyCode == "invalid_path" || proxyCode == "invalid_query" -> ApiException.Kind.CLIENT
                    proxyCode == "plan_restricted" -> ApiException.Kind.CLIENT
                    proxyCode == "upstream_timeout" -> ApiException.Kind.TIMEOUT
                    res.code == 404 -> ApiException.Kind.NOT_FOUND
                    res.code == 429 -> ApiException.Kind.RATE_LIMITED
                    res.code >= 500 -> ApiException.Kind.SERVER
                    else -> ApiException.Kind.CLIENT
                }
                throw ApiException(
                    kind = kind,
                    httpCode = res.code,
                    message = "HTTP ${res.code} for ${request.url.encodedPath}: ${text.take(300)}",
                    retryAfterSeconds = res.header("Retry-After")?.trim()?.toLongOrNull(),
                    body = text.take(4_000),
                )
            }
            return try {
                AppJson.parseToJsonElement(text)
            } catch (e: Exception) {
                throw ApiException(ApiException.Kind.BAD_RESPONSE, res.code, "Invalid JSON from ${request.url.encodedPath}", cause = e)
            }
        }
    }

    companion object {
        fun defaultClient(userAgent: String): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
            }
            .build()
    }
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response)
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWithException(e)
        }
    })
    continuation.invokeOnCancellation { runCatching { cancel() } }
}
