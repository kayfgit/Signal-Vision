package app.signalvision.locate

import app.signalvision.ar.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glow map: a sure estimate lights a small spot, an unsure one a wide dim area. */
class HeatTest {

    /** Coarse 1 m candidates over a 10 × 10 m area holding [background] of the probability, plus fine ones. */
    private fun heat(background: Double, vararg peaks: Triple<Double, Double, Double>): Heat {
        val px = ArrayList<Double>()
        val pz = ArrayList<Double>()
        val side = ArrayList<Double>()
        val w = ArrayList<Double>()
        for (ix in 0 until 10) {
            for (iz in 0 until 10) {
                px += ix + 0.5
                pz += iz + 0.5
                side += 1.0
                w += background / 100
            }
        }
        for ((x, z, weight) in peaks) {
            px += x
            pz += z
            side += 0.25
            w += weight
        }
        val n = px.size
        return Heat.from(px.toDoubleArray(), pz.toDoubleArray(), DoubleArray(n) { 0.8 }, side.toDoubleArray(), w.toDoubleArray())!!
    }

    @Test
    fun aSureEstimateLightsASmallSpot() {
        val h = heat(0.05, Triple(2.1, 7.3, 0.95))
        assertTrue(h.level(2.1f, 7.3f) > 0.9f)
        assertEquals(0f, h.level(8f, 2f), 0.01f)
        assertTrue("spot ${h.areaAbove(0.5f)} m²", h.areaAbove(0.5f) < 1.5f)
    }

    @Test
    fun anUnsureEstimateLightsAWideDimArea() {
        val h = heat(1.0)
        assertTrue("area ${h.areaAbove(0.3f)} m²", h.areaAbove(0.3f) > 30f)
        // Inside the most likely half, but no single bright peak to speak of.
        assertTrue(h.level(5f, 5f) >= 0.5f)
    }

    @Test
    fun twoEqualCandidatesBothGlow() {
        val h = heat(0.02, Triple(1.5, 1.5, 0.49), Triple(8.5, 8.5, 0.49))
        assertTrue(h.level(1.5f, 1.5f) > 0.8f)
        assertTrue(h.level(8.5f, 8.5f) > 0.8f)
        assertEquals(0f, h.level(5f, 5f), 0.01f)
    }

    @Test
    fun heightComesWithItsUncertainty() {
        val h = heat(1.0)
        assertEquals(0.8f, h.heightY, 1e-4f)
        assertEquals("never surer than half a metre", 0.5f, h.heightSdM, 1e-4f)
    }

    @Test
    fun theLocatorsMapPointsAtTheSource() {
        val source = Vec3(4f, 1f, -3f)
        val loc = Locator(LocatorSpec.BLUETOOTH)
        var t = 0L
        // Turn on the spot in three places, as the guide asks.
        for ((x, z) in listOf(0f to 0f, 1.5f to 1f, -1f to 1.5f)) {
            for (i in 0 until 32) {
                val a = 2 * PI * i / 32
                val p = Vec3(x + 0.35f * cos(a).toFloat(), 1.3f, z + 0.35f * sin(a).toFloat())
                val d = max(p.distanceTo(source).toDouble(), 0.3)
                val toward = kotlin.math.atan2((source.z - p.z).toDouble(), (source.x - p.x).toDouble())
                val r = (-60 - 25 * log10(d) - 9 * LocatorMath.body(cos(a - toward), 1.3)).roundToInt()
                loc.add(Sample(p, cos(a).toFloat(), sin(a).toFloat(), r, t))
                t += 300
            }
        }
        val heat = loc.estimate(Vec3(0f, 1.3f, 0f))?.heat
        assertNotNull(heat)
        heat!!
        val atSource = heat.level(4f, -3f)
        val behindYou = heat.level(-4f, 4f)
        assertTrue("at the source $atSource, behind you $behindYou", atSource > 0.4f && behindYou < 0.05f)
    }
}
