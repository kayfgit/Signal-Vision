package app.signalvision.extras

import kotlin.math.abs
import kotlin.math.sqrt

/** One magnetometer reading, with how far it is from the slowly adapting background. */
data class MagnetReading(val microTesla: Float, val baseline: Float, val delta: Float, val spike: Boolean)

/**
 * Field strength from the phone's magnetometer. Earth's field is 25–65 µT; magnets, speakers, motors
 * and some hidden electronics push it up close by. The background adapts slowly, so a sudden change
 * as you sweep the phone over something stands out. Low reliability: steel furniture, rebar and the
 * phone's own electronics do the same, so a spike is a hint, not a find.
 */
class MagnetTracker(private val alpha: Float = 0.005f, private val spikeMicroTesla: Float = 15f) {
    private var baseline = Float.NaN

    fun update(x: Float, y: Float, z: Float): MagnetReading {
        val m = sqrt(x * x + y * y + z * z)
        baseline = if (baseline.isNaN()) m else baseline + (m - baseline) * alpha
        val delta = m - baseline
        return MagnetReading(m, baseline, delta, abs(delta) >= spikeMicroTesla)
    }

    /** Takes the current value as the new background (e.g. after moving to another room). */
    fun resetBaseline() {
        baseline = Float.NaN
    }
}
