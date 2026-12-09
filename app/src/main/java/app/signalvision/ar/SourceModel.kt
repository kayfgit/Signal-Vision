package app.signalvision.ar

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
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
    val readings: Int,
    /** Roughly how far off [position] may be (metres, horizontal): the spread of positions that fit about as well. */
    val uncertaintyM: Float = 0f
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
 * Settings for [SourceModel] in a given setting: indoors with AR tracking (centimetre positions, a few
 * metres of walking) or outdoors with GPS (metre-level noise, tens of metres of walking).
 */
data class FitSpec(
    /** Path-loss exponent n: about 2 in open air, higher with walls and obstacles. */
    val exponent: Float,
    val minReadings: Int,
    val minSpreadM: Float,
    val minSidewaysM: Float,
    val minRangeDb: Int,
    /** How far beyond the readings a source may be. */
    val marginM: Float,
    /** Vertical search range around the readings' heights (0 for flat 2-D maps). */
    val verticalMarginM: Float,
    val coarseStepM: Float,
    val fineStepM: Float,
    /**
     * How much to discount the evidence when judging the uncertainty: readings aren't independent
     * (neighbours share GPS error and the same walls), so the noise is treated as this many times larger.
     */
    val evidenceDiscount: Float = 1f
) {
    companion object {
        val INDOOR = FitSpec(2.5f, 12, 1.5f, 0.35f, 6, 5f, 1.2f, 0.5f, 0.1f)
        val OUTDOOR = FitSpec(2.7f, 8, 15f, 4f, 6, 25f, 0f, 2f, 0.5f, evidenceDiscount = 2f)
    }
}

/**
 * Locates a signal source from readings taken while walking, by fitting the log-distance path-loss
 * model: rssi = P(1 m) − 10·n·log10(distance). It tries candidate positions on a grid (reaching
 * [FitSpec.marginM] beyond where you walked, so it can point across the room or the street) and keeps
 * the one that best explains the readings, then refines it. Walls, bodies and reflections bend real
 * signals, so this is an estimate that improves as you walk around the source from different sides.
 */
object SourceModel {
    const val MIN_DISTANCE_M = 0.3f

    fun problem(readings: List<Reading>, spec: FitSpec = FitSpec.INDOOR): FitProblem? {
        if (readings.size < spec.minReadings) return FitProblem.TOO_FEW_READINGS
        if (SignalTrail.spreadOf(readings.map { it.position }) < spec.minSpreadM) return FitProblem.AREA_TOO_SMALL
        if (sidewaysSpread(readings) < spec.minSidewaysM) return FitProblem.WALK_SIDEWAYS
        if (readings.maxOf { it.rssi } - readings.minOf { it.rssi } < spec.minRangeDb) return FitProblem.SIGNAL_TOO_FLAT
        return null
    }

    fun fit(readings: List<Reading>, spec: FitSpec = FitSpec.INDOOR): SourceFit? {
        if (problem(readings, spec) != null) return null
        val n = readings.size
        val xs = FloatArray(n) { readings[it].position.x }
        val ys = FloatArray(n) { readings[it].position.y }
        val zs = FloatArray(n) { readings[it].position.z }
        val rs = FloatArray(n) { readings[it].rssi.toFloat() }
        val k = 10f * spec.exponent / ln(10f)
        val loss = FloatArray(n)

        // Cost of a candidate source position, with the best-fitting P(1 m) worked out directly.
        val p0Out = FloatArray(1)
        fun cost(sx: Float, sy: Float, sz: Float): Float {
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

        val yMin = ys.min() - spec.verticalMarginM
        val yMax = ys.max() + spec.verticalMarginM
        var best = Vec3.ZERO
        var bestCost = Float.MAX_VALUE
        val tried = ArrayList<FloatArray>() // x, y, z, cost of each coarse candidate
        fun search(x0: Float, x1: Float, z0: Float, z1: Float, y0: Float, y1: Float, step: Float, keep: Boolean) {
            var x = x0
            while (x <= x1) {
                var y = y0
                while (y <= y1 + 1e-4f) {
                    var z = z0
                    while (z <= z1) {
                        val c = cost(x, y, z)
                        if (keep) tried += floatArrayOf(x, y, z, c)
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
        val m = spec.marginM
        search(xs.min() - m, xs.max() + m, zs.min() - m, zs.max() + m, yMin, yMax, spec.coarseStepM, keep = true)
        val c = best
        val r = spec.coarseStepM
        search(c.x - r, c.x + r, c.z - r, c.z + r, max(c.y - r, yMin), min(c.y + r, yMax), spec.fineStepM, keep = false)

        // When the readings can't tell positions apart (a flat valley of near-equal fits), the single best
        // grid point wanders. Average all positions instead, weighted by how well each one fits (a
        // Gaussian likelihood with the noise level the best fit leaves), and report their spread.
        val noiseVar = max(bestCost / max(n - 3, 1), 1f) * spec.evidenceDiscount
        val weights = DoubleArray(tried.size) { exp(-(tried[it][3] - bestCost) / (2.0 * noiseVar)) }
        val wSum = weights.sum()
        var mx = 0.0
        var my = 0.0
        var mz = 0.0
        for (i in tried.indices) {
            mx += weights[i] * tried[i][0]
            my += weights[i] * tried[i][1]
            mz += weights[i] * tried[i][2]
        }
        mx /= wSum
        my /= wSum
        mz /= wSum
        var spread = 0.0
        for (i in tried.indices) {
            val dx = tried[i][0] - mx
            val dz = tried[i][2] - mz
            spread += weights[i] * (dx * dx + dz * dz)
        }
        val uncertainty = sqrt(spread / wSum).toFloat()
        // A tight valley: the refined best point is the sharper answer. A wide one: the average is safer.
        val position = if (uncertainty <= spec.coarseStepM) best else Vec3(mx.toFloat(), my.toFloat(), mz.toFloat())
        val finalCost = cost(position.x, position.y, position.z)
        return SourceFit(position, p0Out[0], spec.exponent, sqrt(finalCost / n), n, max(uncertainty, spec.fineStepM))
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
}
