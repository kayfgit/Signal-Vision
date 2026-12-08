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
 * Tries each public endpoint in turn, so one busy or rate-limited server doesn't break the app.
 */
class OverpassClient(
    private val http: OkHttpClient,
    private val endpoints: List<String> = DEFAULT_ENDPOINTS,
    private val userAgent: String = "SignalVision-Android"
) {

    suspend fun fetch(bbox: BBox): List<Camera> {
        val query = buildQuery(bbox)
        var lastError: Throwable? = null
        for (endpoint in endpoints) {
            try {
                return parse(post(endpoint, query))
            } catch (e: OverpassException) {
                lastError = e
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw OverpassException(
            lastError?.message ?: "No Overpass server answered",
            lastError
        )
    }

    private suspend fun post(endpoint: String, query: String): String {
        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", userAgent)
            .post(FormBody.Builder().add("data", query).build())
            .build()
        val response = http.newCall(request).await()
        response.use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) {
                val reason = when (r.code) {
                    429 -> "rate limited"
                    504 -> "server busy"
                    else -> "HTTP ${r.code}"
                }
                throw OverpassException("${hostOf(endpoint)}: $reason")
            }
            return body
        }
    }

    companion object {
        val DEFAULT_ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
        )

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
                throw OverpassException("Unexpected response from Overpass", e)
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
