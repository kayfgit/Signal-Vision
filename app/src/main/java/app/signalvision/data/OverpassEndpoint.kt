package app.signalvision.data

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient

/** One public Overpass API server. */
class OverpassEndpoint(private val http: OkHttpClient, private val url: String, private val userAgent: String = "SignalVision-Android") :
    CameraSource {
    override val name: String = hostOf(url)

    override suspend fun fetch(bbox: BBox): List<Camera> =
        parse(http.postForm(url, userAgent, "application/json, text/plain;q=0.5, */*;q=0.1", "data", buildQuery(bbox)))

    companion object {
        val DEFAULT_URLS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
            // maps.mail.ru (VK Maps) was suspended in March 2026 and no longer resolves.
        )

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
                throw CameraDataException(serverError?.let { "server error: $it" } ?: "unexpected response (not JSON)", e)
            }
            root["remark"]?.jsonPrimitive?.contentOrNull?.let { remark ->
                // Overpass reports timeouts / memory errors here with HTTP 200 and partial data.
                if (remark.contains("error", ignoreCase = true)) throw CameraDataException(remark)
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
    }
}
