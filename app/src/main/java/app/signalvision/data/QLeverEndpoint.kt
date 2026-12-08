package app.signalvision.data

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient

/**
 * OpenStreetMap camera data from QLever (University of Freiburg), a SPARQL engine over a weekly
 * copy of the whole OSM planet. It runs on separate infrastructure from Overpass, answers a
 * bounding-box query in ~1-2 s, and sends tags as one row per (camera, key, value).
 */
class QLeverEndpoint(
    private val http: OkHttpClient,
    private val url: String = DEFAULT_URL,
    private val userAgent: String = "SignalVision-Android"
) : CameraSource {
    override val name: String = hostOf(url)

    override suspend fun fetch(bbox: BBox): List<Camera> =
        parse(http.postForm(url, userAgent, "application/sparql-results+json", "query", buildQuery(bbox)))

    companion object {
        const val DEFAULT_URL = "https://qlever.dev/api/osm-planet"
        private const val OSM = "https://www.openstreetmap.org/"
        private const val KEY_PREFIX = "${OSM}wiki/Key:"
        private val json = Json { ignoreUnknownKeys = true }

        fun buildQuery(b: BBox): String {
            fun f(v: Double) = String.format(Locale.US, "%.6f", v)
            // The subquery finds the cameras in the box first; tags are joined afterwards.
            // (Joining tags inside the filter made the same query ~10x slower in testing.)
            return """
                PREFIX osmkey: <https://www.openstreetmap.org/wiki/Key:>
                PREFIX geo: <http://www.opengis.net/ont/geosparql#>
                PREFIX geof: <http://www.opengis.net/def/function/geosparql/>
                SELECT ?osm ?lat ?lon ?key ?value WHERE {
                  {
                    SELECT ?osm ?lat ?lon WHERE {
                      { ?osm osmkey:man_made "surveillance" } UNION { ?osm osmkey:highway "speed_camera" }
                      ?osm geo:hasGeometry/geo:asWKT ?wkt .
                      BIND (geof:latitude(geof:centroid(?wkt)) AS ?lat)
                      BIND (geof:longitude(geof:centroid(?wkt)) AS ?lon)
                      FILTER (?lat >= ${f(b.south)} && ?lat <= ${f(b.north)} && ?lon >= ${f(b.west)} && ?lon <= ${f(b.east)})
                    }
                  }
                  ?osm ?key ?value .
                  FILTER (STRSTARTS(STR(?key), "$KEY_PREFIX"))
                }
                LIMIT 200000
            """.trimIndent()
        }

        /** Groups SPARQL result rows (one per tag) into cameras. */
        fun parse(body: String): List<Camera> {
            val root = try {
                json.parseToJsonElement(body).jsonObject
            } catch (e: Exception) {
                throw CameraDataException("unexpected response (not JSON)", e)
            }
            root["exception"]?.jsonPrimitive?.contentOrNull?.let { throw CameraDataException("server error: ${it.take(200)}") }
            val rows = root["results"]?.jsonObject?.get("bindings")?.jsonArray
                ?: throw CameraDataException("unexpected response (no results)")

            class Acc(val lat: Double, val lon: Double, val tags: MutableMap<String, String> = LinkedHashMap())
            val byId = LinkedHashMap<String, Acc>()
            for (row in rows) {
                val r = row as? JsonObject ?: continue
                fun v(name: String) = r[name]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull
                val id = v("osm")?.removePrefix(OSM)?.takeIf { it.count { c -> c == '/' } == 1 } ?: continue
                val lat = v("lat")?.toDoubleOrNull() ?: continue
                val lon = v("lon")?.toDoubleOrNull() ?: continue
                val acc = byId.getOrPut(id) { Acc(lat, lon) }
                val key = v("key")?.takeIf { it.startsWith(KEY_PREFIX) }?.removePrefix(KEY_PREFIX) ?: continue
                acc.tags[decodeKey(key)] = v("value") ?: continue
            }
            return byId.map { (id, a) -> Camera(id, a.lat, a.lon, a.tags) }
        }

        /** osm2rdf percent-encodes unusual characters in keys; ordinary keys pass through unchanged. */
        private fun decodeKey(key: String): String =
            if ('%' !in key) key else runCatching { java.net.URLDecoder.decode(key.replace("+", "%2B"), "UTF-8") }.getOrDefault(key)
    }
}
