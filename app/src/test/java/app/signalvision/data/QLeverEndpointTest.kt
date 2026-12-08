package app.signalvision.data

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class QLeverEndpointTest {

    // Shape copied from a live qlever.dev/api/osm-planet answer (2026-12-08), trimmed.
    private val sample = """
        {"head":{"vars":["osm","lat","lon","key","value"]},"results":{"bindings":[
          {"osm":{"type":"uri","value":"https://www.openstreetmap.org/node/11293322486"},
           "lat":{"datatype":"http://www.w3.org/2001/XMLSchema#decimal","type":"literal","value":"-23.56342724856"},
           "lon":{"datatype":"http://www.w3.org/2001/XMLSchema#decimal","type":"literal","value":"-46.65397870043"},
           "key":{"type":"uri","value":"https://www.openstreetmap.org/wiki/Key:highway"},
           "value":{"type":"literal","value":"speed_camera"}},
          {"osm":{"type":"uri","value":"https://www.openstreetmap.org/node/10000004204"},
           "lat":{"type":"literal","value":"-23.5"},"lon":{"type":"literal","value":"-46.6"},
           "key":{"type":"uri","value":"https://www.openstreetmap.org/wiki/Key:man_made"},
           "value":{"type":"literal","value":"surveillance"}},
          {"osm":{"type":"uri","value":"https://www.openstreetmap.org/node/10000004204"},
           "lat":{"type":"literal","value":"-23.5"},"lon":{"type":"literal","value":"-46.6"},
           "key":{"type":"uri","value":"https://www.openstreetmap.org/wiki/Key:camera:type"},
           "value":{"type":"literal","value":"dome"}},
          {"osm":{"type":"uri","value":"https://www.openstreetmap.org/node/10000004204"},
           "lat":{"type":"literal","value":"-23.5"},"lon":{"type":"literal","value":"-46.6"},
           "key":{"type":"uri","value":"https://www.openstreetmap.org/wiki/Key:camera:direction"},
           "value":{"type":"literal","value":"0-360"}},
          {"osm":{"type":"uri","value":"https://www.openstreetmap.org/way/77"},
           "lat":{"type":"literal","value":"-23.51"},"lon":{"type":"literal","value":"-46.61"},
           "key":{"type":"uri","value":"https://www.openstreetmap.org/wiki/Key:man_made"},
           "value":{"type":"literal","value":"surveillance"}}
        ]},"meta":{"query-time-ms":1109,"result-size-total":5}}
    """.trimIndent()

    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After fun tearDown() = server.close()

    @Test fun groupsTagRowsIntoCameras() {
        val cams = QLeverEndpoint.parse(sample).associateBy { it.id }
        assertEquals(setOf("node/11293322486", "node/10000004204", "way/77"), cams.keys)
        val dome = cams.getValue("node/10000004204")
        assertEquals(CameraKind.DOME, dome.kind)
        assertEquals(mapOf("man_made" to "surveillance", "camera:type" to "dome", "camera:direction" to "0-360"), dome.tags)
        assertEquals(-23.5, dome.lat, 0.0)
        assertEquals(CameraKind.SPEED, cams.getValue("node/11293322486").kind)
        assertEquals(-46.61, cams.getValue("way/77").lon, 0.0)
    }

    @Test fun parsesARealAnswer() {
        // Saved from qlever.dev for the República/Sé area of São Paulo on 2026-12-08.
        val body = javaClass.getResource("/qlever-republica-2026-12-08.json")!!.readText()
        val cams = QLeverEndpoint.parse(body)
        assertEquals(5, cams.size)
        assertTrue(cams.all { it.lat in -23.5520..-23.5400 && it.lon in -46.6400..-46.6250 })
        assertTrue(cams.all { it.tags.isNotEmpty() })
    }

    @Test fun emptyResultIsNoCameras() {
        assertTrue(QLeverEndpoint.parse("""{"head":{"vars":[]},"results":{"bindings":[]}}""").isEmpty())
    }

    @Test fun queryFiltersTheBoxAndAsksForBothTags() {
        val q = QLeverEndpoint.buildQuery(BBox(-23.6, -46.7, -23.5, -46.58))
        assertTrue(q, q.contains("""osmkey:man_made "surveillance""""))
        assertTrue(q, q.contains("""osmkey:highway "speed_camera""""))
        assertTrue(q, q.contains("?lat >= -23.600000 && ?lat <= -23.500000 && ?lon >= -46.700000 && ?lon <= -46.580000"))
    }

    @Test fun sendsSparqlRequestAndParsesAnswer() = runTest {
        server.enqueue(MockResponse.Builder().body(sample).build())
        val cams = QLeverEndpoint(OkHttpClient(), server.url("/api/osm-planet").toString(), "SignalVision/test")
            .fetch(BBox(-23.6, -46.7, -23.5, -46.58))
        assertEquals(3, cams.size)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("SignalVision/test", req.headers["User-Agent"])
        assertEquals("application/sparql-results+json", req.headers["Accept"])
        assertTrue(req.body!!.utf8().startsWith("query="))
    }

    @Test fun serverExceptionTextIsShown() = runTest {
        server.enqueue(MockResponse.Builder().code(400).body("""{"exception":"Invalid SPARQL query: Token \"x\""}""").build())
        try {
            QLeverEndpoint(OkHttpClient(), server.url("/").toString()).fetch(BBox(0.0, 0.0, 0.01, 0.01))
            fail("expected SourceFailure")
        } catch (e: SourceFailure) {
            assertTrue(e.message, e.message!!.contains("HTTP 400"))
            assertTrue(e.message, e.message!!.contains("Invalid SPARQL query"))
        }
    }

    @Test fun answerWithExceptionInsteadOfResultsIsAServerError() {
        try {
            QLeverEndpoint.parse("""{"exception":"out of memory","status":"ERROR"}""")
            fail("expected CameraDataException")
        } catch (e: CameraDataException) {
            assertTrue(e.message, e.message!!.contains("out of memory"))
        }
    }
}
