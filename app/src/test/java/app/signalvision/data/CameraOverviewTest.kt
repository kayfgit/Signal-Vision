package app.signalvision.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The zoomed-out map: counts for the world, and every camera of a big area such as a whole country. */
class CameraOverviewTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeOverview(var counts: Map<Long, Int>, var cameras: List<Camera>) : OverviewSource {
        override val name = "fake"
        var countRequests = 0
        val lightRequests = ArrayList<BBox>()
        var fail: Exception? = null

        override suspend fun fetchCounts(): Map<Long, Int> {
            fail?.let { throw it }
            countRequests++
            return counts
        }

        override suspend fun fetchLight(bbox: BBox): List<Camera> {
            fail?.let { throw it }
            lightRequests += bbox
            return cameras.filter { bbox.contains(it.lat, it.lon) }
        }
    }

    private fun cam(id: Long, lat: Double, lon: Double) = Camera("node/$id", lat, lon, mapOf("camera:type" to "dome"), light = true)

    /** Two cameras near São Paulo, one near Rio, with counts to match. */
    private fun brazil() = FakeOverview(
        counts = mapOf(
            CountGrid.key(CountGrid.index(-23.55), CountGrid.index(-46.63)) to 2,
            CountGrid.key(CountGrid.index(-22.9), CountGrid.index(-43.2)) to 1
        ),
        cameras = listOf(cam(1, -23.55, -46.63), cam(2, -23.56, -46.64), cam(3, -22.9, -43.2))
    )

    private val wholeCountry = BBox(-34.0, -74.0, 5.5, -34.5)

    private fun repo(src: OverviewSource, file: java.io.File? = null, now: () -> Long = { 1_000_000L }) =
        CameraRepository(CameraFetcher(emptyList()), null, src, file, now)

    @Test fun aWholeCountryLoadsInOneGo() = runTest {
        val src = brazil()
        val repo = repo(src)
        assertEquals(CameraRepository.OverviewResult.Loaded(3), repo.ensureOverview(wholeCountry))
        assertEquals(setOf("node/1", "node/2", "node/3"), repo.cameras.value.keys)
        // One request for the cameras, covering just the squares that have any.
        assertEquals(1, src.lightRequests.size)
        val asked = src.lightRequests.single()
        assertTrue(asked.south >= -24.0 && asked.north <= -22.0 && asked.west >= -47.0 && asked.east <= -43.0)
        assertTrue(repo.isOverviewCovered(wholeCountry))
        assertEquals(CameraRepository.OverviewResult.UpToDate, repo.ensureOverview(wholeCountry))
        assertEquals(1, src.countRequests)
        assertEquals(1, src.lightRequests.size)
    }

    @Test fun seaAndEmptyLandNeedNoRequest() = runTest {
        val src = brazil()
        val repo = repo(src)
        assertEquals(CameraRepository.OverviewResult.UpToDate, repo.ensureOverview(BBox(-10.0, -30.0, -5.0, -25.0)))
        assertTrue(src.lightRequests.isEmpty())
    }

    @Test fun tooManyCamerasShowsOnlyTheCounts() = runTest {
        val src = brazil()
        src.counts = mapOf(CountGrid.key(100, 20) to (CameraRepository.LIGHT_MAX + 1).toInt())
        val repo = repo(src)
        val r = repo.ensureOverview(BBox(45.0, 5.0, 55.0, 15.0))
        assertEquals(CameraRepository.OverviewResult.TooMany(CameraRepository.LIGHT_MAX + 1), r)
        assertTrue(src.lightRequests.isEmpty())
        assertTrue("the counts are all it can show", repo.isOverviewCovered(BBox(45.0, 5.0, 55.0, 15.0)))
        assertEquals(CameraRepository.LIGHT_MAX + 1, repo.counts.value!!.total)
    }

    @Test fun detailedCamerasWinOverLightOnes() = runTest {
        val src = brazil()
        val detail = object : CameraSource {
            override val name = "detail"
            override suspend fun fetch(bbox: BBox) = listOf(
                Camera(
                    "node/1",
                    -23.55,
                    -46.63,
                    mapOf(
                        "camera:type" to "dome",
                        "operator" to "City"
                    )
                )
            )
        }
        val repo = CameraRepository(CameraFetcher(listOf(detail)), null, src, null) { 1_000_000L }
        repo.ensureOverview(wholeCountry)
        repo.ensureLoaded(BBox(-23.56, -46.64, -23.54, -46.62))
        val one = repo.cameras.value.getValue("node/1")
        assertFalse(one.light)
        assertEquals("City", one.operator)
        assertTrue(repo.cameras.value.getValue("node/3").light)
    }

    @Test fun keptOnTheDeviceForNextTime() = runTest {
        val file = tmp.newFile("overview.json").also { it.delete() }
        repo(brazil(), file).ensureOverview(wholeCountry)
        val offline = brazil().apply { fail = java.io.IOException("offline") }
        val again = repo(offline, file)
        again.restore()
        assertEquals(setOf("node/1", "node/2", "node/3"), again.cameras.value.keys)
        assertEquals(3L, again.counts.value!!.total)
        assertTrue(again.cameras.value.values.all { it.light && it.kind == CameraKind.DOME })
        assertEquals(CameraRepository.OverviewResult.UpToDate, again.ensureOverview(wholeCountry))
    }

    @Test fun aFailingServerIsLeftAloneForAWhile() = runTest {
        var now = 1_000_000L
        val src = brazil().apply { fail = java.io.IOException("timeout") }
        val repo = repo(src) { now }
        assertTrue(repo.ensureOverview(wholeCountry) is CameraRepository.OverviewResult.Unavailable)
        src.fail = null
        assertTrue("paused", repo.ensureOverview(wholeCountry) is CameraRepository.OverviewResult.Unavailable)
        assertEquals(0, src.countRequests)
        now += CameraRepository.OVERVIEW_PAUSE_MS + 1
        assertEquals(CameraRepository.OverviewResult.Loaded(3), repo.ensureOverview(wholeCountry))
    }

    @Test fun withoutAnOverviewSourceNothingChanges() = runTest {
        val repo = CameraRepository(CameraFetcher(emptyList()), null)
        assertEquals(CameraRepository.OverviewResult.Unavailable(null), repo.ensureOverview(wholeCountry))
        assertNull(repo.counts.value)
    }

    @Test fun theServerIsAskedOffTheCallersThread() = runTest {
        // Phone test of 0.17.0: zoomed all the way out, "Loading cameras", then nothing. The map calls in from
        // Android's main thread, where reading a network answer throws (NetworkOnMainThreadException); the
        // detail loader always moved to a background thread, the overview didn't.
        val caller = Thread.currentThread()
        val threads = ArrayList<Thread>()
        val src = object : OverviewSource {
            override val name = "strict"
            override suspend fun fetchCounts(): Map<Long, Int> {
                threads += Thread.currentThread()
                return brazil().counts
            }
            override suspend fun fetchLight(bbox: BBox): List<Camera> {
                threads += Thread.currentThread()
                return brazil().cameras.filter { bbox.contains(it.lat, it.lon) }
            }
        }
        assertEquals(CameraRepository.OverviewResult.Loaded(3), repo(src).ensureOverview(wholeCountry))
        assertEquals(2, threads.size)
        assertTrue("asked on ${threads.map { it.name }}", threads.none { it === caller })
    }

    @Test fun aFailureSaysWhatWentWrong() = runTest {
        val src = brazil().apply { fail = java.io.IOException("timeout") }
        val r = repo(src).ensureOverview(wholeCountry)
        assertEquals(CameraRepository.OverviewResult.Unavailable("fake: timeout"), r)
    }

    // ---- QLever's answers ----

    @Test fun readsQLeverCounts() {
        val body = "?la\t?lo\t?n\n-48.0\t-94.0\t12\n-46.0\t-93.0\t\"7\"^^<http://www.w3.org/2001/XMLSchema#int>\n0.0\t65.0\t16\n"
        val counts = QLeverEndpoint.parseCounts(body)
        assertEquals(mapOf(CountGrid.key(-48, -94) to 12, CountGrid.key(-46, -93) to 7, CountGrid.key(0, 65) to 16), counts)
        assertEquals(12, CountGrid(counts, 0).count(-23.9, -46.9))
    }

    @Test fun readsQLeverLightCameras() {
        // As QLever answered for Brazil (columns: speed flag, then OverviewSource.LIGHT_KEYS without highway).
        val osm = "<https://www.openstreetmap.org/"
        val body = "?osm\t?lat\t?lon\t?speed\t?t0\t?t1\t?t2\t?t3\t?t4\t?t5\n" +
            "${osm}node/10000004204>\t-26.77156531883\t-48.64963608668\t\t\t\t\"camera\"\t\"panning\"\t\"0-360\"\t\n" +
            "${osm}node/42>\t-23.5\t-46.6\t\t\t\t\t\t\t\n" +
            "${osm}node/10001184724>\t-29.22052189635\t-65.7740325907\t1\t\t\t\t\t\t\"0\"\n"
        val cams = QLeverEndpoint.parseLight(body).associateBy { it.id }
        assertEquals(setOf("node/10000004204", "node/42", "node/10001184724"), cams.keys)
        val ptz = cams.getValue("node/10000004204")
        assertEquals(CameraKind.PTZ, ptz.kind)
        assertEquals(mapOf("surveillance:type" to "camera", "camera:type" to "panning", "camera:direction" to "0-360"), ptz.tags)
        assertEquals(CameraKind.UNKNOWN, cams.getValue("node/42").kind)
        val speed = cams.getValue("node/10001184724")
        assertEquals(CameraKind.SPEED, speed.kind)
        assertEquals("0", speed.tags["direction"])
        assertTrue(cams.values.all { it.light })
    }

    @Test fun aQLeverErrorIsReportedNotMistakenForNoCameras() {
        val e = runCatching { QLeverEndpoint.parseLight("""{"exception":"Query timed out","status":"ERROR"}""") }.exceptionOrNull()
        assertTrue(e is CameraDataException && e.message!!.contains("Query timed out"))
    }

    @Test fun quotedValuesAreUnescaped() {
        assertEquals("a\tb \"c\"", SparqlTsv.value("\"a\\tb \\\"c\\\"\""))
        assertEquals("pt", SparqlTsv.value("\"pt\"@en")?.let { "pt" })
    }

    @Test fun theLightQueryAsksOnlyForTheTagsTheMapDraws() {
        val q = QLeverEndpoint.buildLightQuery(BBox(-34.0, -74.0, 5.5, -34.5))
        assertTrue(q.contains("OPTIONAL { ?osm osmkey:camera:direction") && q.contains("osmkey:surveillance:type"))
        assertFalse("highway is one of the biggest keys: never looked up", q.contains("OPTIONAL { ?osm osmkey:highway"))
        assertTrue(q.contains("?lat >= -34.000000"))
        assertFalse(q.contains("osmkey:operator"))
        assertTrue(QLeverEndpoint.buildCountQuery().contains("GROUP BY ?la ?lo"))
    }

    @Test fun theEndpointServesTheOverview() = runTest {
        val srv = mockwebserver3.MockWebServer().apply {
            dispatcher = object : mockwebserver3.Dispatcher() {
                override fun dispatch(request: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse {
                    val body = request.body?.utf8().orEmpty()
                    return mockwebserver3.MockResponse.Builder().body(
                        if ("GROUP+BY" in
                            body
                        ) {
                            "?la\t?lo\t?n\n-48.0\t-94.0\t1\n"
                        } else {
                            "?osm\t?lat\t?lon\t?key\t?value\n<https://www.openstreetmap.org/node/1>\t-23.5\t-46.6\t\t\n"
                        }
                    ).build()
                }
            }
            start()
        }
        val q = QLeverEndpoint(OkHttpClient(), srv.url("/").toString())
        assertEquals(1, q.fetchCounts().size)
        assertEquals("node/1", q.fetchLight(wholeCountry).single().id)
        assertEquals("text/tab-separated-values", srv.takeRequest().headers["Accept"])
        srv.close()
    }
}
