package app.signalvision.locate

import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Counting footsteps from the accelerometer, and following them without the camera. */
class StepCounterTest {
    private val rnd = Random(7)

    /** [seconds] of accelerometer magnitudes at 50 Hz: gravity, a bounce of [bounce] m/s² at [stepsPerSec], noise. */
    private fun count(seconds: Double, stepsPerSec: Double, bounce: Double, noise: Double = 0.25): Int {
        val d = StepDetector()
        var steps = 0
        var t = 0.0
        while (t < seconds) {
            val m = StepDetector.GRAVITY + bounce * sin(2 * PI * stepsPerSec * t) + rnd.nextGaussian() * noise
            if (d.onSample((t * 1000).toLong(), m.toFloat())) steps++
            t += 0.02
        }
        return steps
    }

    @Test
    fun countsAnOrdinaryWalk() {
        val steps = count(10.0, 1.8, 2.5)
        assertTrue("$steps steps", steps in 17..19)
    }

    @Test
    fun countsASlowCarefulWalk() {
        val steps = count(10.0, 1.1, 1.8)
        assertTrue("$steps steps", steps in 10..12)
    }

    @Test
    fun standingOrTurningOnTheSpotIsNoStep() {
        assertEquals(0, count(20.0, 0.0, 0.0))
        // Turning slowly: small, slow sways of the hand.
        assertEquals(0, count(20.0, 0.4, 0.6))
    }

    @Test
    fun stepsMoveYouWhereThePhonePoints() {
        val r = DeadReckoning()
        repeat(4) { r.onStep(1f, 0f) }
        repeat(2) { r.onStep(0f, -1f) }
        val p = r.phone(0f, -1f)
        assertEquals(4 * DeadReckoning.STEP_M, p.x, 1e-4f)
        assertEquals(-2 * DeadReckoning.STEP_M - DeadReckoning.ARM_M, p.z, 1e-4f)
    }

    @Test
    fun turningOnTheSpotCirclesThePhoneAroundYou() {
        val r = DeadReckoning()
        val east = r.phone(1f, 0f)
        val west = r.phone(-1f, 0f)
        assertEquals(2 * DeadReckoning.ARM_M, east.distanceTo(west), 1e-4f)
    }
}
