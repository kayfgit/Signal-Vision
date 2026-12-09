package app.signalvision.log

import app.signalvision.ar.FitProblem
import app.signalvision.data.Geo
import kotlin.math.log10
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceLocatorTest {
    private val camLat = -23.5500
    private val camLon = -46.6300

    /** A walk around a block: readings with ~8 m GPS jitter and ±3 dB noise from a source at the corner. */
    private fun walkAroundBlock(
        seed: Int = 1,
        jitter: Double = 8.0,
        noise: Int = 3,
        srcE: Double = 0.0,
        srcN: Double = 0.0
    ): List<GeoSample> {
        val rnd = Random(seed)
        val out = ArrayList<GeoSample>()
        // Square loop 80 m on a side, offset so the source sits 25 m inside one edge.
        val corners = listOf(-30.0 to -25.0, 50.0 to -25.0, 50.0 to 55.0, -30.0 to 55.0, -30.0 to -25.0)
        for (leg in 0 until 4) {
            val (e0, n0) = corners[leg]
            val (e1, n1) = corners[leg + 1]
            for (i in 0 until 40) {
                val t = i / 40.0
                val e = e0 + (e1 - e0) * t + (if (jitter > 0) rnd.nextDouble(-jitter, jitter) else 0.0)
                val n = n0 + (n1 - n0) * t + (if (jitter > 0) rnd.nextDouble(-jitter, jitter) else 0.0)
                val trueE = e0 + (e1 - e0) * t
                val trueN = n0 + (n1 - n0) * t
                val d = kotlin.math.hypot(trueE - srcE, trueN - srcN).coerceAtLeast(1.0)
                val rssi = (-35 - 27 * log10(d)).toInt() + rnd.nextInt(-noise, noise + 1)
                val (la1, lo1) = Geo.destination(camLat, camLon, 90.0, e)
                val (la, _) = Geo.destination(la1, lo1, 0.0, n)
                val (_, lo) = Geo.destination(camLat, camLon, 90.0, e)
                out += GeoSample(la, lo, rssi, 8f, i.toLong())
            }
        }
        return out
    }

    @Test fun locatesASourceInsideTheLoop() {
        val est = SourceLocator.locate(walkAroundBlock())!!
        assertNull(est.problem)
        assertNotNull(est.lat)
        val err = Geo.distance(est.lat!!, est.lon!!, camLat, camLon)
        assertTrue("estimate $err m away", err < 15.0)
        assertTrue(est.cells.size < 160) // jittery samples were averaged into cells
    }

    @Test fun staysCloseAcrossNoisyWalks() {
        // Phone GPS is often off by 5-10 m; with ±3 dB signal noise the estimate should still land close.
        for (seed in 1..6) {
            val e = SourceLocator.locate(walkAroundBlock(seed, jitter = 8.0))!!
            val err = Geo.distance(e.lat!!, e.lon!!, camLat, camLon)
            assertTrue("seed $seed: $err m", err < 10.0)
            assertTrue(e.uncertaintyM!! < 15f)
        }
    }

    @Test fun pointsBeyondTheWalkForASourceJustOutsideIt() {
        // The source is 15 m outside the loop's east side: the power-weighted centre can only point inside.
        val e = SourceLocator.locate(walkAroundBlock(seed = 4, jitter = 5.0, srcE = 65.0, srcN = 15.0))!!
        val (la1, lo1) = Geo.destination(camLat, camLon, 90.0, 65.0)
        val (srcLat, _) = Geo.destination(la1, lo1, 0.0, 15.0)
        val err = Geo.distance(e.lat!!, e.lon!!, srcLat, lo1)
        val centroidErr = Geo.distance(e.centroidLat, e.centroidLon, srcLat, lo1)
        assertTrue("fit $err m vs centroid $centroidErr m", err < 12.0 && err < centroidErr)
    }

    @Test fun aLongWalkStaysFastAndUsesOnlyNearbyReadings() {
        // The loop around the source plus 2 km of walking elsewhere, where the signal is still faintly "heard"
        // (or confused with noise). Far readings must neither slow the fit down nor drag the estimate away.
        val rnd = Random(9)
        val far = (0 until 600).map { i ->
            val (la, lo) = Geo.destination(camLat, camLon, 120.0, 300.0 + i * 3.0)
            GeoSample(la, lo, -95 + rnd.nextInt(-2, 3))
        }
        val samples = walkAroundBlock(seed = 2) + far
        SourceLocator.locate(samples) // warm up
        val start = System.nanoTime()
        val e = SourceLocator.locate(samples)!!
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 500)
        assertTrue(Geo.distance(e.lat!!, e.lon!!, camLat, camLon) < 10.0)
        assertTrue(e.cells.size > 300) // the map still shows every spot measured
    }

    @Test fun tooLittleWalkingSaysSo() {
        val few = walkAroundBlock().take(3)
        val est = SourceLocator.locate(few)!!
        assertEquals(FitProblem.TOO_FEW_READINGS, est.problem)
        assertNull(est.lat)
        // The centroid is still there as a rough hint.
        assertTrue(Geo.distance(est.centroidLat, est.centroidLon, camLat, camLon) < 100.0)
    }

    @Test fun binsAverageNearbyReadings() {
        val f = LocalFrame(camLat, camLon)
        val cells = SourceLocator.bin(
            listOf(GeoSample(camLat, camLon, -50), GeoSample(camLat + 1e-6, camLon, -60), GeoSample(camLat + 0.001, camLon, -70)),
            f
        )
        assertEquals(2, cells.size)
        assertEquals(-55, cells.first().rssi)
        assertEquals(2, cells.first().samples)
    }

    @Test fun nothingLoggedNothingToSay() {
        assertNull(SourceLocator.locate(emptyList()))
    }
}
