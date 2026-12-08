package app.signalvision.data

import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CameraRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun response(vararg cams: Triple<Long, Double, Double>) = """
        {"elements":[${cams.joinToString(",") { (id, lat, lon) ->
        """{"type":"node","id":$id,"lat":$lat,"lon":$lon,"tags":{"man_made":"surveillance"}}"""
    }}]}
    """.trimIndent()

    private fun server(body: () -> String): MockWebServer = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse.Builder().body(body()).build()
        }
        start()
    }

    @Test fun gridKeysRoundTrip() {
        val k = CameraRepository.key(-1176, -2332)
        assertEquals(-1176, CameraRepository.latIndex(k))
        assertEquals(-2332, CameraRepository.lonIndex(k))
    }

    @Test fun fetchesOnceThenServesFromCacheAndDisk() = runTest {
        var now = 1_000_000L
        val srv = server { response(Triple(1, 10.005, 20.005), Triple(2, 10.015, 20.015)) }
        val file = tmp.newFile("cache.json").also { it.delete() }
        val client = CameraFetcher(listOf(OverpassEndpoint(OkHttpClient(), srv.url("/").toString())))
        val repo = CameraRepository(client, file) { now }
        val view = BBox(10.001, 20.001, 10.019, 20.019)

        assertFalse(repo.isCovered(view))
        assertEquals(CameraRepository.LoadResult.Loaded(2), repo.ensureLoaded(view))
        assertTrue(repo.isCovered(view))
        assertEquals(CameraRepository.LoadResult.UpToDate, repo.ensureLoaded(view))
        assertEquals(1, srv.requestCount)
        assertTrue(file.exists())

        // A fresh repository restores from disk without network.
        val repo2 = CameraRepository(client, file) { now }
        repo2.restore()
        assertEquals(setOf("node/1", "node/2"), repo2.cameras.value.keys)
        assertTrue(repo2.isCovered(view))

        // After the stale period it fetches again.
        now += CameraRepository.STALE_AFTER_MS + 1
        repo.ensureLoaded(view)
        assertEquals(2, srv.requestCount)
        srv.close()
    }

    @Test fun refetchReplacesRemovedCameras() = runTest {
        var round = 0
        val srv = server {
            round++
            if (round == 1) {
                response(Triple(1, 10.005, 20.005), Triple(2, 10.006, 20.006))
            } else {
                response(Triple(2, 10.006, 20.006))
            }
        }
        val repo = CameraRepository(CameraFetcher(listOf(OverpassEndpoint(OkHttpClient(), srv.url("/").toString()))), null)
        val view = BBox(10.001, 20.001, 10.009, 20.009)
        repo.ensureLoaded(view)
        assertEquals(2, repo.cameras.value.size)
        repo.ensureLoaded(view, force = true)
        assertEquals(setOf("node/2"), repo.cameras.value.keys)
        srv.close()
    }

    @Test fun hugeAreaIsRefused() = runTest {
        val repo = CameraRepository(CameraFetcher(listOf(OverpassEndpoint(OkHttpClient(), "http://127.0.0.1:1/"))), null)
        assertEquals(CameraRepository.LoadResult.AreaTooLarge, repo.ensureLoaded(BBox(0.0, 0.0, 1.0, 1.0)))
    }
}
