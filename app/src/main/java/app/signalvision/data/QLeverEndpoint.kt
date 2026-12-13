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
 *
 * It also serves the zoomed-out map ([OverviewSource]): counts for the whole world (~2 s, ~40 KB) and
 * the cameras of a whole country with only the tags needed to draw them (Brazil: ~1.3 s, ~0.6 MB),
 * as tab-separated values, which QLever writes several times faster than JSON for big answers.
 */
class QLeverEndpoint(
    private val http: OkHttpClient,
    private val url: String = DEFAULT_URL,
    private val userAgent: String = "SignalVision-Android"
) : CameraSource,
    OverviewSource {
    override val name: String = hostOf(url)

    override suspend fun fetch(bbox: BBox): List<Camera> =
        parse(http.postForm(url, userAgent, "application/sparql-results+json", "query", buildQuery(bbox)))

    override suspend fun fetchCounts(): Map<Long, Int> = parseCounts(http.postForm(url, userAgent, TSV, "query", buildCountQuery()))

    override suspend fun fetchLight(bbox: BBox): List<Camera> =
        parseLight(http.postForm(url, userAgent, TSV, "query", buildLightQuery(bbox)))

    companion object {
        const val DEFAULT_URL = "https://qlever.dev/api/osm-planet"
        private const val OSM = "https://www.openstreetmap.org/"
        private const val KEY_PREFIX = "${OSM}wiki/Key:"
        private val json = Json { ignoreUnknownKeys = true }
        private const val TSV = "text/tab-separated-values"
        private const val PREFIXES = """PREFIX osmkey: <https://www.openstreetmap.org/wiki/Key:>
PREFIX geo: <http://www.opengis.net/ont/geosparql#>
PREFIX geof: <http://www.opengis.net/def/function/geosparql/>"""

        /** Cameras per [CountGrid.CELL_DEG] square, worldwide. */
        fun buildCountQuery(): String {
            val cell = String.format(Locale.US, "%.4f", CountGrid.CELL_DEG)
            return """
                |$PREFIXES
                |SELECT ?la ?lo (COUNT(?osm) AS ?n) WHERE {
                |  { ?osm osmkey:man_made "surveillance" } UNION { ?osm osmkey:highway "speed_camera" }
                |  ?osm geo:hasGeometry/geo:asWKT ?wkt .
                |  BIND (FLOOR(geof:latitude(geof:centroid(?wkt)) / $cell) AS ?la)
                |  BIND (FLOOR(geof:longitude(geof:centroid(?wkt)) / $cell) AS ?lo)
                |}
                |GROUP BY ?la ?lo
            """.trimMargin()
        }

        /**
         * The cameras in [b] with only [OverviewSource.LIGHT_KEYS], one row each. Each tag is its own
         * OPTIONAL (one value per key in OSM): joining "any of these keys" scanned every such tag in the
         * world and took ~8 s for Brazil, this takes ~2 s. Speed cameras are marked by the UNION branch
         * instead of looking up "highway", one of the biggest keys there is.
         */
        fun buildLightQuery(b: BBox): String {
            fun f(v: Double) = String.format(Locale.US, "%.6f", v)
            val vars = LIGHT_COLUMNS.indices.joinToString(" ") { "?t$it" }
            val optionals = LIGHT_COLUMNS.withIndex().joinToString("\n") { (i, k) -> "|  OPTIONAL { ?osm osmkey:$k ?t$i }" }
            return """
                |$PREFIXES
                |SELECT ?osm ?lat ?lon ?speed $vars WHERE {
                |  { ?osm osmkey:man_made "surveillance" } UNION { ?osm osmkey:highway "speed_camera" BIND (1 AS ?speed) }
                |  ?osm geo:hasGeometry/geo:asWKT ?wkt .
                |  BIND (geof:latitude(geof:centroid(?wkt)) AS ?lat)
                |  BIND (geof:longitude(geof:centroid(?wkt)) AS ?lon)
                |  FILTER (?lat >= ${f(b.south)} && ?lat <= ${f(b.north)} && ?lon >= ${f(b.west)} && ?lon <= ${f(b.east)})
                $optionals
                |}
                |LIMIT $LIGHT_LIMIT
            """.trimMargin()
        }

        /** The tags the light query asks for, in column order after ?speed. */
        private val LIGHT_COLUMNS = OverviewSource.LIGHT_KEYS - "highway"

        /** Most cameras one light query returns (the map asks for at most [CameraRepository.LIGHT_MAX] at a time). */
        const val LIGHT_LIMIT = 150_000

        fun parseCounts(body: String): Map<Long, Int> {
            checkTsv(body)
            val out = HashMap<Long, Int>()
            for (r in SparqlTsv.rows(body)) {
                val la = r.getOrNull(0)?.toDoubleOrNull()?.toInt() ?: continue
                val lo = r.getOrNull(1)?.toDoubleOrNull()?.toInt() ?: continue
                val n = r.getOrNull(2)?.toIntOrNull() ?: continue
                if (n > 0) out[CountGrid.key(la, lo)] = n
            }
            return out
        }

        fun parseLight(body: String): List<Camera> {
            checkTsv(body)
            val byId = LinkedHashMap<String, Camera>()
            for (r in SparqlTsv.rows(body)) {
                val id = r.getOrNull(0)?.removePrefix(OSM)?.takeIf { it.count { c -> c == '/' } == 1 } ?: continue
                val lat = r.getOrNull(1)?.toDoubleOrNull() ?: continue
                val lon = r.getOrNull(2)?.toDoubleOrNull() ?: continue
                val tags = LinkedHashMap<String, String>()
                if (r.getOrNull(3) != null) tags["highway"] = "speed_camera"
                LIGHT_COLUMNS.forEachIndexed { i, k -> r.getOrNull(4 + i)?.let { tags[k] = it } }
                // A camera that is both (rare) comes twice: keep everything known about it.
                val seen = byId[id]
                byId[id] = Camera(id, lat, lon, if (seen == null) tags else seen.tags + tags, light = true)
            }
            return byId.values.toList()
        }

        /** QLever reports a failed query as JSON even when asked for TSV. */
        private fun checkTsv(body: String) {
            if (body.startsWith("?")) return
            val err = Regex(""""exception"\s*:\s*"((?:[^"\\]|\\.){1,200})""").find(body)?.groupValues?.get(1)
            throw CameraDataException(err?.let { "server error: $it" } ?: "unexpected response (not TSV)")
        }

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
