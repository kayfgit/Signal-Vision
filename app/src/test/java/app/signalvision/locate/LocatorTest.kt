package app.signalvision.locate

import app.signalvision.ar.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocatorTest {
    private val source = Vec3(4f, 1f, -3f)

    /** Ideal strength: path loss with n = 2.5 plus a 9 dB body shadow, no noise. */
    private fun rssi(p: Vec3, fx: Double, fz: Double, p0: Double = -60.0): Int {
        val d = max(p.distanceTo(source).toDouble(), 0.3)
        val toward = atan2((source.z - p.z).toDouble(), (source.x - p.x).toDouble())
        val cosA = cos(atan2(fz, fx) - toward)
        return (p0 - 25 * log10(d) - 9 * LocatorMath.body(cosA, 1.3)).roundToInt()
    }

    /** A slow turn on the spot at (x, z), the phone held 35 cm in front. */
    private fun spin(loc: Locator, x: Float, z: Float, readings: Int = 32, t0: Long = 0) {
        for (i in 0 until readings) {
            val a = 2 * PI * i / readings
            val p = Vec3(x + 0.35f * cos(a).toFloat(), 1.3f, z + 0.35f * sin(a).toFloat())
            loc.add(Sample(p, cos(a).toFloat(), sin(a).toFloat(), rssi(p, cos(a), sin(a)), t0 + i * 300L))
        }
    }

    private fun bearingError(e: LocateEstimate): Double {
        val truth = atan2((source.z - e.from.z).toDouble(), (source.x - e.from.x).toDouble())
        val est = atan2(e.direction.z.toDouble(), e.direction.x.toDouble())
        var d = abs(truth - est) % (2 * PI)
        if (d > PI) d = 2 * PI - d
        return d * 180 / PI
    }

    @Test
    fun noEstimateFromAHandfulOfReadings() {
        val loc = Locator(LocatorSpec.BLUETOOTH)
        loc.add(Sample(Vec3.ZERO, 1f, 0f, -70, 0))
        loc.add(Sample(Vec3.ZERO, 1f, 0f, -71, 100))
        assertNull(loc.estimate(Vec3.ZERO))
    }

    @Test
    fun oneTurnOnTheSpotGivesTheDirection() {
        val loc = Locator(LocatorSpec.BLUETOOTH)
        spin(loc, 0f, 0f)
        val e = loc.estimate(Vec3(0f, 1.3f, 0f))
        assertNotNull(e)
        assertTrue("bearing off by ${bearingError(e!!)}°", bearingError(e) < 20)
        // From one spot the distance can't be pinned down: the range must stay honest about that.
        assertTrue("range ${e.distanceLowM}..${e.distanceHighM}", e.distanceHighM / e.distanceLowM > 1.5f)
    }

    @Test
    fun turnsAroundItFindThePosition() {
        val loc = Locator(LocatorSpec.BLUETOOTH)
        spin(loc, 0f, 0f)
        spin(loc, 2.5f, 1.5f, t0 = 20_000)
        spin(loc, 6.5f, -1f, t0 = 40_000)
        spin(loc, 3f, -5.5f, t0 = 60_000)
        val e = loc.estimate(Vec3(3f, 1.3f, -5.5f))!!
        val err = hypot((e.position.x - source.x).toDouble(), (e.position.z - source.z).toDouble())
        assertTrue("position off by $err m", err < 1.0)
        assertTrue("bearing off by ${bearingError(e)}°", bearingError(e) < 15)
        assertEquals(2.5f, e.exponent, 0.8f)
    }

    @Test
    fun roundTripRangesAloneTrilaterate() {
        val loc = Locator(LocatorSpec.WIFI)
        for ((i, p) in listOf(Vec3(0f, 1.3f, 0f), Vec3(3f, 1.3f, 1f), Vec3(6f, 1.3f, -1f), Vec3(2f, 1.3f, -5f)).withIndex()) {
            repeat(5) { loc.addRange(RangeSample(p, p.distanceTo(source) + 0.3f, 1f, i * 1000L + it)) }
        }
        val e = loc.estimate(Vec3(6f, 1.3f, -1f))!!
        val err = hypot((e.position.x - source.x).toDouble(), (e.position.z - source.z).toDouble())
        assertTrue("position off by $err m", err < 1.0)
    }

    @Test
    fun aThousandReadingsInOnePlaceStillCountAsOnePlace() {
        val few = Locator(LocatorSpec.BLUETOOTH)
        val many = Locator(LocatorSpec.BLUETOOTH)
        spin(few, 0f, 0f, readings = 16)
        spin(many, 0f, 0f, readings = 1600)
        val a = few.estimate(Vec3(0f, 1.3f, 0f))!!
        val b = many.estimate(Vec3(0f, 1.3f, 0f))!!
        // Shadowing is shared by everything at one spot: more readings there narrow the distance range only a little.
        assertTrue(
            "${b.distanceHighM / b.distanceLowM} vs ${a.distanceHighM / a.distanceLowM}",
            b.distanceHighM / b.distanceLowM > 0.6f * a.distanceHighM / a.distanceLowM
        )
    }

    @Test
    fun staleWifiRepeatsAreDropped() {
        val loc = Locator(LocatorSpec.WIFI)
        assertTrue(loc.add(Sample(Vec3.ZERO, 1f, 0f, -50, 0)))
        assertFalse(loc.add(Sample(Vec3(1f, 0f, 0f), 1f, 0f, -50, 1000)))
        assertTrue(loc.add(Sample(Vec3(1f, 0f, 0f), 1f, 0f, -52, 2000)))
        assertTrue(loc.add(Sample(Vec3(2f, 0f, 0f), 1f, 0f, -52, 5000)))
        assertEquals(3, loc.readings())
        // Bluetooth reports each advert, so equal values are real readings.
        val ble = Locator(LocatorSpec.BLUETOOTH)
        assertTrue(ble.add(Sample(Vec3.ZERO, 1f, 0f, -50, 0)))
        assertTrue(ble.add(Sample(Vec3.ZERO, 1f, 0f, -50, 100)))
    }

    @Test
    fun choleskySolvesASmallSystem() {
        val a = doubleArrayOf(4.0, 0.0, 0.0, 2.0, 5.0, 0.0, 0.4, 1.0, 3.0)
        val full = doubleArrayOf(4.0, 2.0, 0.4, 2.0, 5.0, 1.0, 0.4, 1.0, 3.0)
        LocatorMath.choleskyInPlace(a, 3)
        val x = DoubleArray(3)
        val b = doubleArrayOf(1.0, 2.0, 3.0)
        val logDet = LocatorMath.solve3(full, b, x)
        for (i in 0 until 3) {
            val row = (0 until 3).sumOf { full[i * 3 + it] * x[it] }
            assertEquals(b[i], row, 1e-9)
        }
        val l = (0 until 3).map { a[it * 3 + it] }
        assertEquals(2 * l.sumOf { kotlin.math.ln(it) }, logDet, 1e-9)
    }
}
