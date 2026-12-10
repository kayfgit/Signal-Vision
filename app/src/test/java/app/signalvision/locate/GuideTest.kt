package app.signalvision.locate

import app.signalvision.ar.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTest {
    private fun estimate(spread: Float, distance: Float, within: Float = 0f, dir: Vec3 = Vec3(1f, 0f, 0f)) = LocateEstimate(
        position = Vec3(distance, 1f, 0f),
        from = Vec3.ZERO,
        direction = dir,
        spreadDeg = spread,
        distanceM = distance,
        distanceLowM = distance * 0.7f,
        distanceHighM = distance * 1.4f,
        withinOneMetre = within,
        positionSdM = 1f,
        readings = 50,
        ranges = 0,
        rssiAt1m = -60f,
        exponent = 2.5f,
        bodyLossDb = 7f
    )

    /** Turns a full circle with one reading per 10°. */
    private fun spin(g: Guide, t0: Long): Long {
        var t = t0
        for (i in 0 until 72) {
            val a = 2 * PI * i / 72
            g.onReading(Vec3.ZERO, cos(a).toFloat(), sin(a).toFloat(), t)
            t += 250
        }
        return t
    }

    @Test
    fun startsByTurningThenWalksWhenTheWayIsClear() {
        val g = Guide(4f)
        assertEquals(Move.SPIN, g.update(Vec3.ZERO, 0, null).move)
        val t = spin(g, 0)
        val ins = g.update(Vec3.ZERO, t, estimate(spread = 20f, distance = 6f))
        assertEquals(Move.WALK, ins.move)
        assertEquals(1f, ins.heading!!.x, 1e-6f)
        assertTrue(ins.metresLeft > 1f)
    }

    @Test
    fun stepsAsideWhenTheDirectionIsVague() {
        val g = Guide(4f)
        g.update(Vec3.ZERO, 0, null)
        val t = spin(g, 0)
        val ins = g.update(Vec3.ZERO, t, estimate(spread = 120f, distance = 6f))
        assertEquals(Move.STEP_ASIDE, ins.move)
        // Sideways to the best guess.
        assertEquals(0f, ins.heading!!.x, 1e-6f)
    }

    @Test
    fun turnStaysOpenUntilEveryDirectionHasReadings() {
        val g = Guide(4f)
        g.update(Vec3.ZERO, 0, null)
        for (i in 0 until 20) g.onReading(Vec3.ZERO, 1f, 0f, i * 100L) // all facing one way
        val ins = g.update(Vec3.ZERO, 2000, estimate(spread = 20f, distance = 6f))
        assertEquals(Move.SPIN, ins.move)
        assertEquals(1, ins.sectorsDone.count { it })
    }

    @Test
    fun slowSignalsTurnSlowly() {
        val fast = Guide(5f)
        val slow = Guide(0.3f)
        assertTrue(slow.turnDegPerSec < fast.turnDegPerSec)
    }

    @Test
    fun foundWhenItIsMostLikelyWithinAMetre() {
        val g = Guide(4f)
        g.update(Vec3.ZERO, 0, null)
        val t = spin(g, 0)
        assertEquals(Move.FOUND, g.update(Vec3.ZERO, t, estimate(spread = 60f, distance = 0.6f, within = 0.8f)).move)
        // And back to walking if newer readings put it well away.
        assertEquals(Move.WALK, g.update(Vec3.ZERO, t + 1000, estimate(spread = 20f, distance = 4f, within = 0.05f)).move)
    }

    @Test
    fun relativeAngleIsPositiveToTheLeft() {
        // ARCore: y up, the camera starts facing −z; −x is then to the left.
        val left = Guide.relativeAngle(0f, -1f, Vec3(-1f, 0f, 0f))
        assertEquals(PI.toFloat() / 2, left, 1e-5f)
        assertEquals(0f, Guide.relativeAngle(0f, -1f, Vec3(0f, 0f, -1f)), 1e-5f)
    }
}
