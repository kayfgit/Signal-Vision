package app.signalvision.data

import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class OverpassException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Fetches surveillance points from the OpenStreetMap Overpass API.
 *
 * Public Overpass servers are shared and overloaded, so this client is deliberately polite:
 * - it tries each server in turn and reports every server's failure, not just the last one;
 * - a server that failed is paused (longer for "rate limited" or "refused") and skipped until
 *   the pause ends, so panning the map after an error doesn't hammer anyone;
 * - a server-side error (HTML error page / runtime error) gets one immediate retry on the same
 *   server, because load-balanced instances may route the retry to a healthy worker.
 */
class OverpassClient(
    private val http: OkHttpClient,
    private val endpoints: List<String> = DEFAULT_ENDPOINTS,
    private val userAgent: String = "SignalVision-Android",
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val pausedUntil = HashMap<String, Long>()

    suspend fun fetch(bbox: BBox): List<Camera> {
        val query = buildQuery(bbox)
        val now = clock()
        val available = synchronized(pausedUntil) { endpoints.filter { (pausedUntil[it] ?: 0L) <= now } }
        if (available.isEmpty()) {
            val wait = synchronized(pausedUntil) { endpoints.minOf { pausedUntil[it] ?: 0L } } - now
            throw OverpassException("All map data servers are paused after errors. Try again in ${formatWait(wait)}.")
        }

        val failures = mutableListOf<String>()
        for (endpoint in available) {
            var attempt = 0
            while (true) {
                attempt++
                val failure = try {
                    return parse(post(endpoint, query))
                } catch (e: ServerFailure) {
                    e
                } catch (e: OverpassException) {
                    // Valid HTTP 200 but an error page / runtime error: the server itself is unwell.
                    ServerFailure(e.message ?: "server error", SERVER_ERROR_PAUSE_MS, retrySameServer = true)
                } catch (e: IOException) {
                    ServerFailure(e.message ?: e.javaClass.simpleName, NETWORK_PAUSE_MS, retrySameServer = false)
                }
                if (failure.retrySameServer && attempt == 1) continue
                synchronized(pausedUntil) { pausedUntil[endpoint] = clock() + failure.pauseMs }
                failures += "${hostOf(endpoint)}: ${failure.message}"
                break
            }
        }
        throw OverpassException(failures.joinToString("\n"))
    }

    private class ServerFailure(message: String, val pauseMs: Long, val retrySameServer: Boolean) : IOException(message)

    private suspend fun post(endpoint: String, query: String): String {
        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain;q=0.5, */*;q=0.1")
            .post(FormBody.Builder().add("data", query).build())
            .build()
        val response = http.newCall(request).await()
        response.use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw failureFor(r.code, r.header("Retry-After"))
            return body
        }
    }

    private fun failureFor(code: Int, retryAfter: String?): ServerFailure {
        val retryAfterMs = retryAfter?.trim()?.toLongOrNull()?.takeIf { it in 1..3600 }?.times(1000)
        return when (code) {
            429 -> ServerFailure("rate limited (HTTP 429)", retryAfterMs ?: RATE_LIMIT_PAUSE_MS, false)

            403, 406 -> ServerFailure("refused this app (HTTP $code)", REFUSED_PAUSE_MS, false)

            in 500..599 -> ServerFailure(
                if (code == 504) "server busy (HTTP 504)" else "server error (HTTP $code)",
                retryAfterMs ?: SERVER_ERROR_PAUSE_MS,
                false
            )

            else -> ServerFailure("HTTP $code", SERVER_ERROR_PAUSE_MS, false)
        }
    }

    companion object {
        val DEFAULT_ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
            // maps.mail.ru (VK Maps) was suspended in March 2026 and no longer resolves.
        )

        const val SERVER_ERROR_PAUSE_MS = 30_000L
        const val NETWORK_PAUSE_MS = 30_000L
        const val RATE_LIMIT_PAUSE_MS = 90_000L
        const val REFUSED_PAUSE_MS = 30 * 60_000L

        private val htmlError = Regex("""Error</strong>:\s*([^<]+)""")

        private val json = Json { ignoreUnknownKeys = true }

        fun buildQuery(b: BBox): String {
            val box = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", b.south, b.west, b.north, b.east)
            return """
                [out:json][timeout:25];
                (
                  node["man_made"="surveillance"]($box);
                  way["man_made"="surveillance"]($box);
                  node["highway"="speed_camera"]($box);
                );
                out center qt;
            """.trimIndent()
        }

        /** Parses an Overpass JSON response into cameras. Elements without coordinates are skipped. */
        fun parse(body: String): List<Camera> {
            val root = try {
                json.parseToJsonElement(body).jsonObject
            } catch (e: Exception) {
                val serverError = htmlError.find(body)?.groupValues?.get(1)?.trim()
                throw OverpassException(serverError?.let { "server error: $it" } ?: "unexpected response (not JSON)", e)
            }
            root["remark"]?.jsonPrimitive?.contentOrNull?.let { remark ->
                // Overpass reports timeouts / memory errors here with HTTP 200 and partial data.
                if (remark.contains("error", ignoreCase = true)) throw OverpassException(remark)
            }
            val elements = root["elements"]?.jsonArray ?: return emptyList()
            return elements.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val type = o["type"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val pos = if (type == "node") o else o["center"]?.jsonObject
                val lat = pos?.get("lat")?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lon = pos["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val tags = o["tags"]?.jsonObject
                    ?.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }
                    ?.toMap()
                    .orEmpty()
                Camera("$type/$id", lat, lon, tags)
            }
        }

        private fun hostOf(url: String) = url.substringAfter("://").substringBefore('/')

        private fun formatWait(ms: Long): String {
            val s = ((ms + 999) / 1000).coerceAtLeast(1)
            return if (s < 90) "$s s" else "${(s + 59) / 60} min"
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
