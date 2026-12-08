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

class OverpassEndpointTest {

    private val sample = """
        {
          "version": 0.6,
          "elements": [
            {"type":"node","id":101,"lat":-23.5501,"lon":-46.6331,
             "tags":{"man_made":"surveillance","surveillance:type":"camera","camera:type":"dome","camera:direction":"SE"}},
            {"type":"way","id":202,"center":{"lat":-23.551,"lon":-46.634},"nodes":[1,2,3],
             "tags":{"man_made":"surveillance","surveillance:type":"guard"}},
            {"type":"node","id":303,"lat":-23.552,"lon":-46.635,"tags":{"highway":"speed_camera"}},
            {"type":"way","id":404,"tags":{"man_made":"surveillance"}}
          ]
        }
    """.trimIndent()

    private lateinit var a: MockWebServer
    private lateinit var b: MockWebServer

    @Before fun setUp() {
        a = MockWebServer().apply { start() }
        b = MockWebServer().apply { start() }
    }

    @After fun tearDown() {
        a.close()
        b.close()
    }

    @Test fun parsesNodesWaysAndSkipsElementsWithoutPosition() {
        val cams = OverpassEndpoint.parse(sample)
        assertEquals(listOf("node/101", "way/202", "node/303"), cams.map { it.id })
        assertEquals(CameraKind.DOME, cams[0].kind)
        assertEquals(135.0, cams[0].directions.single().center, 0.0)
        assertEquals(-23.551, cams[1].lat, 0.0)
        assertEquals(CameraKind.GUARD, cams[1].kind)
        assertEquals(CameraKind.SPEED, cams[2].kind)
    }

    @Test fun runtimeErrorRemarkIsAFailure() {
        try {
            OverpassEndpoint.parse("""{"elements":[],"remark":"runtime error: Query timed out in \"query\""}""")
            fail("expected CameraDataException")
        } catch (e: CameraDataException) {
            assertTrue(e.message!!.contains("timed out"))
        }
    }

    @Test fun queryUsesSouthWestNorthEastOrder() {
        val q = OverpassEndpoint.buildQuery(BBox(-23.6, -46.7, -23.5, -46.6))
        assertTrue(q, q.contains("node[\"man_made\"=\"surveillance\"](-23.600000,-46.700000,-23.500000,-46.600000);"))
        assertTrue(q.contains("out center qt;"))
    }

    @Test fun fallsBackToNextServerWhenRateLimited() = runTest {
        a.enqueue(MockResponse.Builder().code(429).body("slow down").build())
        b.enqueue(MockResponse.Builder().code(200).body(sample).build())
        val client = CameraFetcher(listOf(a, b).map { OverpassEndpoint(OkHttpClient(), it.url("/api").toString()) })
        val cams = client.fetch(BBox(-23.6, -46.7, -23.5, -46.6))
        assertEquals(3, cams.size)
        val req = b.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.body!!.utf8().startsWith("data="))
    }

    // ---- Reliability bugs found on-device (v0.1.0): see CHANGELOG 0.1.1 ----

    private val htmlRuntimeError = """
        <?xml version="1.0" encoding="UTF-8"?>
        <html><head><title>OSM3S Response</title></head><body>
        <p>The data included in this document is from www.openstreetmap.org.</p>
        <p><strong style="color:#FF0000">Error</strong>: runtime error: open64: 2 No such file or directory /opt/osm/db//osm3s_osm_base Unix_Socket::7 </p>
        </body></html>
    """.trimIndent()

    private var now = 0L
    private fun client(vararg servers: MockWebServer) = CameraFetcher(
        servers.map { OverpassEndpoint(OkHttpClient(), it.url("/api/interpreter").toString()) },
        clock = { now }
    )
    private val box = BBox(-23.6, -46.7, -23.5, -46.6)

    @Test fun errorMessageNamesEveryServersFailure() = runTest {
        a.enqueue(MockResponse.Builder().code(406).build())
        b.enqueue(MockResponse.Builder().code(500).build())
        try {
            client(a, b).fetch(box)
            fail("expected CameraDataException")
        } catch (e: CameraDataException) {
            assertTrue(e.message, e.message!!.contains("406"))
            assertTrue(e.message, e.message!!.contains("500"))
        }
    }

    @Test fun htmlErrorPageExplainsTheServerError() {
        try {
            OverpassEndpoint.parse(htmlRuntimeError)
            fail("expected CameraDataException")
        } catch (e: CameraDataException) {
            assertTrue(e.message, e.message!!.contains("runtime error: open64"))
        }
    }

    @Test fun serverSideErrorIsRetriedOnceOnTheSameServer() = runTest {
        // Load-balanced instances (e.g. private.coffee workers h1/h3): another worker may be healthy.
        a.enqueue(MockResponse.Builder().code(200).body(htmlRuntimeError).build())
        a.enqueue(MockResponse.Builder().code(200).body(sample).build())
        assertEquals(3, client(a).fetch(box).size)
        assertEquals(2, a.requestCount)
    }

    @Test fun rateLimitedServerIsSkippedUntilItsCooldownEnds() = runTest {
        val c = client(a, b)
        a.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "120").build())
        repeat(3) { b.enqueue(MockResponse.Builder().code(200).body(sample).build()) }
        c.fetch(box)
        now += 60_000
        c.fetch(box)
        assertEquals("rate-limited server must not be asked again during its cooldown", 1, a.requestCount)
        assertEquals(2, b.requestCount)
        now += 61_000
        a.enqueue(MockResponse.Builder().code(200).body(sample).build())
        c.fetch(box)
        assertEquals(2, a.requestCount)
    }

    @Test fun refusedServerIsPausedForLong() = runTest {
        val c = client(a, b)
        a.enqueue(MockResponse.Builder().code(406).build())
        repeat(2) { b.enqueue(MockResponse.Builder().code(200).body(sample).build()) }
        c.fetch(box)
        now += 10 * 60_000
        c.fetch(box)
        assertEquals(1, a.requestCount)
    }

    @Test fun whenEveryServerIsPausedNoRequestIsSent() = runTest {
        val c = client(a)
        a.enqueue(MockResponse.Builder().code(429).build())
        try {
            c.fetch(box)
            fail()
        } catch (_: CameraDataException) {
        }
        try {
            c.fetch(box)
            fail("expected CameraDataException")
        } catch (e: CameraDataException) {
            assertTrue(e.message, e.message!!.contains("paused", ignoreCase = true))
        }
        assertEquals(1, a.requestCount)
    }

    @Test fun identifiesItselfAndAsksForJson() = runTest {
        a.enqueue(MockResponse.Builder().code(200).body(sample).build())
        OverpassEndpoint(OkHttpClient(), a.url("/").toString(), userAgent = "SignalVision/test").fetch(box)
        val req = a.takeRequest()
        assertEquals("SignalVision/test", req.headers["User-Agent"])
        assertTrue(req.headers["Accept"].orEmpty().contains("application/json"))
    }

    @Test fun suspendedVkMirrorIsNotUsed() {
        assertTrue(OverpassEndpoint.DEFAULT_URLS.none { "mail.ru" in it })
    }

    @Test fun allServersFailingThrows() = runTest {
        a.enqueue(MockResponse.Builder().code(504).build())
        b.enqueue(MockResponse.Builder().code(500).build())
        val client = CameraFetcher(listOf(a, b).map { OverpassEndpoint(OkHttpClient(), it.url("/").toString()) })
        try {
            client.fetch(BBox(0.0, 0.0, 0.01, 0.01))
            fail("expected CameraDataException")
        } catch (e: CameraDataException) {
            assertTrue(e.message!!.contains("HTTP 500"))
        }
    }
}
