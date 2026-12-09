package app.signalvision.ar

import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** A signal reading and where the phone was when it was taken. */
data class Reading(val position: Vec3, val rssi: Int)

/** Where the signal most likely comes from, and how strong it should be anywhere around it. */
data class SourceFit(
    val position: Vec3,
    /** Predicted strength 1 m from the source, dBm. */
    val rssiAt1m: Float,
    val exponent: Float,
    /** How far readings are from the model on average (dB). Lower is more trustworthy. */
    val rmsDb: Float,
    val readings: Int
) {
    /** Predicted signal strength (dBm) at [p]. */
    fun predict(p: Vec3): Float = predict(p.x, p.y, p.z)

    fun predict(x: Float, y: Float, z: Float): Float {
        val dx = x - position.x
        val dy = y - position.y
        val dz = z - position.z
        return rssiAt1m - 10f * exponent * log10(max(sqrt(dx * dx + dy * dy + dz * dz), SourceModel.MIN_DISTANCE_M))
    }
}

/** Why there's no estimate yet, in terms of what to do about it. */
enum class FitProblem { TOO_FEW_READINGS, AREA_TOO_SMALL, WALK_SIDEWAYS, SIGNAL_TOO_FLAT }

/**
 * Locates a signal source from readings taken while walking, by fitting the log-distance path-loss
 * model: rssi = P(1 m) − 10·n·log10(distance). It tries candidate positions on a grid (reaching
 * [MARGIN_M] beyond where you walked, so it can point across the room) and keeps the one that best
 * explains the readings, then refines it. Walls, bodies and reflections bend real signals, so this is
 * an estimate that improves as you walk around the source from different sides.
 */
object SourceModel {
    const val EXPONENT = 2.5f
    const val MIN_READINGS = 12
    const val MIN_SPREAD_M = 1.5f
    const val MIN_SIDEWAYS_M = 0.35f
    const val MIN_RANGE_DB = 6
    const val MARGIN_M = 5f
    const val MIN_DISTANCE_M = 0.3f

    fun problem(readings: List<Reading>): FitProblem? {
        if (readings.size < MIN_READINGS) return FitProblem.TOO_FEW_READINGS
        if (SignalTrail.spreadOf(readings.map { it.position }) < MIN_SPREAD_M) return FitProblem.AREA_TOO_SMALL
        if (sidewaysSpread(readings) < MIN_SIDEWAYS_M) return FitProblem.WALK_SIDEWAYS
        if (readings.maxOf { it.rssi } - readings.minOf { it.rssi } < MIN_RANGE_DB) return FitProblem.SIGNAL_TOO_FLAT
        return null
    }

    fun fit(readings: List<Reading>): SourceFit? {
        if (problem(readings) != null) return null
        val n = readings.size
        val xs = FloatArray(n) { readings[it].position.x }
        val ys = FloatArray(n) { readings[it].position.y }
        val zs = FloatArray(n) { readings[it].position.z }
        val rs = FloatArray(n) { readings[it].rssi.toFloat() }
        val k = 10f * EXPONENT / ln(10f)

        // Cost of a candidate source position, with the best-fitting P(1 m) worked out directly.
        val p0Out = FloatArray(1)
        fun cost(sx: Float, sy: Float, sz: Float): Float {
            val loss = FloatArray(n)
            var sum = 0f
            for (i in 0 until n) {
                val dx = xs[i] - sx
                val dy = ys[i] - sy
                val dz = zs[i] - sz
                val d = max(sqrt(dx * dx + dy * dy + dz * dz), MIN_DISTANCE_M)
                loss[i] = k * ln(d)
                sum += rs[i] + loss[i]
            }
            val p0 = (sum / n).coerceIn(-80f, -15f) // physically plausible strength at 1 m
            var c = 0f
            for (i in 0 until n) {
                val e = rs[i] - (p0 - loss[i])
                c += e * e
            }
            p0Out[0] = p0
            return c
        }

        var best = Vec3.ZERO
        var bestCost = Float.MAX_VALUE
        fun search(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, step: Float) {
            var x = x0
            while (x <= x1) {
                var y = y0
                while (y <= y1) {
                    var z = z0
                    while (z <= z1) {
                        val c = cost(x, y, z)
                        if (c < bestCost) {
                            bestCost = c
                            best = Vec3(x, y, z)
                        }
                        z += step
                    }
                    y += step
                }
                x += step
            }
        }
        search(
            xs.min() - MARGIN_M,
            xs.max() + MARGIN_M,
            ys.min() - 1.2f,
            ys.max() + 1.2f,
            zs.min() - MARGIN_M,
            zs.max() + MARGIN_M,
            COARSE_STEP_M
        )
        val c = best
        search(
            c.x - COARSE_STEP_M,
            c.x + COARSE_STEP_M,
            c.y - COARSE_STEP_M,
            c.y + COARSE_STEP_M,
            c.z - COARSE_STEP_M,
            c.z + COARSE_STEP_M,
            FINE_STEP_M
        )
        cost(best.x, best.y, best.z)
        return SourceFit(best, p0Out[0], EXPONENT, sqrt(bestCost / n), n)
    }

    /**
     * Colour strength for the AR view: 0 = pale (weak or nothing), 1 = full colour. Steeper than the
     * list's signal bars so only genuinely strong areas light up.
     */
    fun displayStrength(rssi: Float): Float = ((rssi + 85f) / 45f).coerceIn(0f, 1f).pow(1.5f)

    /** Standard deviation of the readings across the main walking direction (horizontal plane), metres. */
    fun sidewaysSpread(readings: List<Reading>): Float {
        val mx = readings.map { it.position.x }.average().toFloat()
        val mz = readings.map { it.position.z }.average().toFloat()
        var sxx = 0f
        var szz = 0f
        var sxz = 0f
        for (r in readings) {
            val dx = r.position.x - mx
            val dz = r.position.z - mz
            sxx += dx * dx
            szz += dz * dz
            sxz += dx * dz
        }
        val n = readings.size
        sxx /= n
        szz /= n
        sxz /= n
        // Smaller eigenvalue of the 2×2 covariance matrix.
        val tr = sxx + szz
        val det = sxx * szz - sxz * sxz
        val minor = tr / 2f - sqrt(max(tr * tr / 4f - det, 0f))
        return sqrt(max(minor, 0f))
    }

    private const val COARSE_STEP_M = 0.5f
    private const val FINE_STEP_M = 0.1f
}
