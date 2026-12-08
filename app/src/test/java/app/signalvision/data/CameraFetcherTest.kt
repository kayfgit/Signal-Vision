package app.signalvision.data

import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CameraFetcherTest {

    private val box = BBox(0.0, 0.0, 0.01, 0.01)
    private val cam = Camera("node/1", 0.005, 0.005, mapOf("man_made" to "surveillance"))
    private var now = 0L

    /** A source that runs the next scripted behaviour on each call. */
    private class FakeSource(override val name: String, vararg script: suspend () -> List<Camera>) : CameraSource {
        private val steps = ArrayDeque(script.toList())
        var calls = 0
        override suspend fun fetch(bbox: BBox): List<Camera> {
            calls++
            return (steps.removeFirstOrNull() ?: { throw IOException("no more scripted answers") })()
        }
    }

    private suspend fun expectFailure(block: suspend () -> Unit): String {
        try {
            block()
        } catch (e: CameraDataException) {
            return e.message!!
        }
        fail("expected CameraDataException")
        error("unreachable")
    }

    // Bug (0.1.1, on-device): once every server was paused, the message replaced the real reasons.
    @Test fun pausedMessageStillSaysWhyEachServerFailed() = runTest {
        val a = FakeSource("server-a", { throw SourceFailure.forHttpStatus(406, null) })
        val brokenWorker: suspend () -> List<Camera> = { throw CameraDataException("server error: runtime error: open64") }
        val b = FakeSource("server-b", brokenWorker, brokenWorker) // the same-server retry hits the broken worker too
        val fetcher = CameraFetcher(listOf(a, b)) { now }
        expectFailure { fetcher.fetch(box) }
        val msg = expectFailure { fetcher.fetch(box) }
        assertTrue(msg, msg.contains("paused", ignoreCase = true))
        assertTrue(msg, msg.contains("server-a: refused this app (HTTP 406)"))
        assertTrue(msg, msg.contains("server-b: server error: runtime error: open64"))
    }

    // Bug (0.1.1, on-device): tapping "retry" did nothing while servers were paused after ordinary errors.
    @Test fun manualRetryIgnoresPausesAfterOrdinaryErrors() = runTest {
        val a = FakeSource("server-a", { throw IOException("timeout") }, { listOf(cam) })
        val fetcher = CameraFetcher(listOf(a)) { now }
        expectFailure { fetcher.fetch(box) }
        assertEquals(listOf(cam), fetcher.fetch(box, manual = true))
        assertEquals(2, a.calls)
    }

    @Test fun manualRetryStillRespectsRateLimitsAndRefusals() = runTest {
        val a = FakeSource("server-a", { throw SourceFailure.forHttpStatus(429, null) })
        val b = FakeSource("server-b", { throw SourceFailure.forHttpStatus(406, null) })
        val fetcher = CameraFetcher(listOf(a, b)) { now }
        expectFailure { fetcher.fetch(box) }
        expectFailure { fetcher.fetch(box, manual = true) }
        assertEquals(1, a.calls)
        assertEquals(1, b.calls)
    }

    // Bug (0.1.1, on-device): a server that never answered kept the scan spinning for minutes.
    @Test fun aServerThatNeverAnswersIsAbandoned() = runTest {
        val silent = FakeSource("silent", { awaitCancellation() })
        val good = FakeSource("good", { listOf(cam) })
        val fetcher = CameraFetcher(listOf(silent, good), clock = { now }, sourceTimeLimitMs = 300)
        val started = System.nanoTime()
        assertEquals(listOf(cam), fetcher.fetch(box))
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("gave up after $tookMs ms", tookMs < 5_000)
        assertTrue(CameraFetcher.SOURCE_TIME_LIMIT_MS <= 40_000)
    }
}
