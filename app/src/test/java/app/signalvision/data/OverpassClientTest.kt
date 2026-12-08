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

class OverpassClientTest {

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
        val cams = OverpassClient.parse(sample)
        assertEquals(listOf("node/101", "way/202", "node/303"), cams.map { it.id })
        assertEquals(CameraKind.DOME, cams[0].kind)
        assertEquals(135.0, cams[0].directions.single().center, 0.0)
        assertEquals(-23.551, cams[1].lat, 0.0)
        assertEquals(CameraKind.GUARD, cams[1].kind)
        assertEquals(CameraKind.SPEED, cams[2].kind)
    }

    @Test fun runtimeErrorRemarkIsAFailure() {
        try {
            OverpassClient.parse("""{"elements":[],"remark":"runtime error: Query timed out in \"query\""}""")
            fail("expected OverpassException")
        } catch (e: OverpassException) {
            assertTrue(e.message!!.contains("timed out"))
        }
    }

    @Test fun queryUsesSouthWestNorthEastOrder() {
        val q = OverpassClient.buildQuery(BBox(-23.6, -46.7, -23.5, -46.6))
        assertTrue(q, q.contains("node[\"man_made\"=\"surveillance\"](-23.600000,-46.700000,-23.500000,-46.600000);"))
        assertTrue(q.contains("out center qt;"))
    }

    @Test fun fallsBackToNextServerWhenRateLimited() = runTest {
        a.enqueue(MockResponse.Builder().code(429).body("slow down").build())
        b.enqueue(MockResponse.Builder().code(200).body(sample).build())
        val client = OverpassClient(OkHttpClient(), listOf(a.url("/api").toString(), b.url("/api").toString()))
        val cams = client.fetch(BBox(-23.6, -46.7, -23.5, -46.6))
        assertEquals(3, cams.size)
        val req = b.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.body!!.utf8().startsWith("data="))
    }

    @Test fun allServersFailingThrows() = runTest {
        a.enqueue(MockResponse.Builder().code(504).build())
        b.enqueue(MockResponse.Builder().code(500).build())
        val client = OverpassClient(OkHttpClient(), listOf(a.url("/").toString(), b.url("/").toString()))
        try {
            client.fetch(BBox(0.0, 0.0, 0.01, 0.01))
            fail("expected OverpassException")
        } catch (e: OverpassException) {
            assertTrue(e.message!!.contains("HTTP 500"))
        }
    }
}
