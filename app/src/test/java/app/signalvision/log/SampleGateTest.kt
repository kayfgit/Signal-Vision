package app.signalvision.log

import app.signalvision.data.Geo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleGateTest {
    private val lat = -23.55
    private val lon = -46.63

    private fun fix(t: Long, metersNorth: Double = 0.0, acc: Float = 5f): SampleGate.Fix {
        val (la, lo) = Geo.destination(lat, lon, 0.0, metersNorth)
        return SampleGate.Fix(la, lo, acc, t)
    }

    @Test fun needsAGoodRecentFix() {
        val g = SampleGate()
        assertFalse(g.accept("a", null, 0))
        assertFalse(g.accept("a", fix(0, acc = 60f), 0)) // too inaccurate
        assertFalse(g.accept("a", fix(0), 20_000)) // too old
        assertTrue(g.accept("a", fix(0), 1_000))
    }

    @Test fun walkingLogsEveryCoupleOfSecondsPerSignal() {
        val g = SampleGate()
        assertTrue(g.accept("a", fix(0), 0))
        assertTrue(g.accept("b", fix(0), 0)) // other signals are independent
        assertFalse(g.accept("a", fix(1_000, 1.5), 1_000))
        assertTrue(g.accept("a", fix(2_500, 4.0), 2_500))
    }

    @Test fun standingStillLogsRarely() {
        val g = SampleGate()
        assertTrue(g.accept("a", fix(0), 0))
        assertFalse(g.accept("a", fix(5_000, 1.0), 5_000))
        assertFalse(g.accept("a", fix(10_000, 1.0), 10_000))
        assertTrue(g.accept("a", fix(16_000, 1.0), 16_000))
    }
}
