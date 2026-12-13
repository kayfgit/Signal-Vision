package app.signalvision.locate

import app.signalvision.ar.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the locator assumes about a kind of radio and about indoor propagation. The numbers come from
 * published measurements (see docs/LOCATING.md): log-normal shadowing of about 6 dB that stays similar
 * over about 2 m (Gudmundson's model), path-loss exponents between 2 and 3.5 indoors, and a body that
 * blocks 5–15 dB at 2.4 GHz when it is between the phone and the source.
 */
data class LocatorSpec(
    /** Strength 1 m from the source, dBm: prior mean and spread. */
    val p0Mean: Double,
    val p0Sd: Double,
    /** Path-loss exponent n. */
    val exponentMean: Double = 2.6,
    val exponentSd: Double = 0.6,
    /** Extra loss when your body is between the phone and the source, dB. */
    val bodyMean: Double = 7.0,
    val bodySd: Double = 3.0,
    /** How narrow the body's shadow is: loss = B·((1 − cos α)/2)^shape, α = angle off the source. */
    val bodyShape: Double = 1.3,
    /** Shadowing (walls, furniture): spread in dB and how far apart two spots must be to differ, metres. */
    val shadowSd: Double = 6.0,
    val shadowCorrM: Double = 2.0,
    /** Fast fading of a single reading, dB, and how many readings at one spot still add new information. */
    val fadingSd: Double = 4.0,
    val fadingCap: Int = 4,
    /** What the model leaves out (antenna pattern, people moving), per spot and direction, dB. */
    val modelSd: Double = 2.0,
    /** Readings are grouped by spot (a square this big) and by which way the phone faced. */
    val cellM: Double = 0.5,
    val sectors: Int = 8,
    /** At most this many groups go into the estimate; beyond that the squares grow. */
    val maxBins: Int = 90,
    /** How far beyond where you've been a source may be, metres. */
    val marginM: Double = 12.0,
    val coarseStepM: Double = 1.0,
    val fineDivisions: Int = 4,
    val refineCells: Int = 60,
    /** Source height relative to the phone, tried in turn (sources sit on floors, desks and ceilings). */
    val heightOffsets: List<Double> = listOf(-1.0, -0.3, 0.7),
    /** Wi-Fi round-trip-time ranging: typical error of one averaged range and its bias, metres. */
    val rangeSdM: Double = 1.0,
    val rangeBiasSdM: Double = 1.5,
    val rangeOffsetM: Double = 0.3,
    /**
     * Prior belief that the source is near where you've been: weight falls by e every this many metres
     * from the nearest reading. You search where you can hear it, and indoors that's rarely far.
     */
    val nearbyPriorM: Double = 6.0,
    /**
     * A repeat of the same strength within this many milliseconds is dropped: the connected Wi-Fi's
     * strength is only refreshed every few seconds, and polling it faster just repeats an old value,
     * which would be filed under wherever the phone has moved since.
     */
    val staleMs: Long = 0
) {
    companion object {
        /** Bluetooth beacons, tags, earbuds: weak and varied transmitters, many readings a second. */
        val BLUETOOTH = LocatorSpec(p0Mean = -62.0, p0Sd = 10.0, fadingCap = 8)

        /** Wi-Fi access points and cameras: strong transmitters, a reading every second or few. */
        val WIFI = LocatorSpec(p0Mean = -40.0, p0Sd = 10.0, fadingCap = 3, staleMs = 2900)
    }
}

/** One signal reading with where the phone was and which way it faced (horizontal camera direction). */
data class Sample(val position: Vec3, val facingX: Float, val facingZ: Float, val rssi: Int, val timeMs: Long)

/** One Wi-Fi round-trip-time distance measurement, metres. */
data class RangeSample(val position: Vec3, val rangeM: Float, val sdM: Float, val timeMs: Long)

/**
 * The locator's belief about where the source is.
 *
 * [direction] is the most likely horizontal direction from where you stand ([from]) as a unit vector in
 * AR world space, and [spreadDeg] the half-width of the arc that holds 68% of the probability.
 * [distanceM] is the median distance, with 68% of the probability between [distanceLowM] and
 * [distanceHighM].
 */
data class LocateEstimate(
    /** Best position: the posterior median along each axis (robust to a long tail of far-off candidates). */
    val position: Vec3,
    val from: Vec3,
    val direction: Vec3,
    val spreadDeg: Float,
    val distanceM: Float,
    val distanceLowM: Float,
    val distanceHighM: Float,
    /** Chance the source is within 1 m (horizontally) of [from]. */
    val withinOneMetre: Float,
    /** Standard deviation of the position along its widest axis, metres. */
    val positionSdM: Float,
    val readings: Int,
    val ranges: Int,
    /** Most likely strength at 1 m, path-loss exponent and body loss, at the best position. */
    val rssiAt1m: Float,
    val exponent: Float,
    val bodyLossDb: Float,
    /** Where the source probably is, square by square (for the AR view's glow). */
    val heat: Heat? = null,
    /** What [heat] was made from (for trying other glow styles in tests). */
    internal val candidates: Candidates? = null
) {
    /**
     * Where to put the source marker: the single most likely spot. The [position] median can land
     * between two likely spots, on empty floor, and point the wrong way.
     */
    val marker: Vec3 get() = heat?.let { Vec3(it.peakX, it.heightY, it.peakZ) } ?: position
}

/**
 * Collects readings for one signal and estimates where it comes from. Safe to [add] from one thread
 * (the AR frame loop) while [estimate] runs on another.
 */
class Locator(val spec: LocatorSpec, private val maxSamples: Int = 6000) {
    private val samples = ArrayList<Sample>()
    private val ranges = ArrayList<RangeSample>()

    private var lastRssi = Int.MIN_VALUE
    private var lastKeptMs = Long.MIN_VALUE

    /** Adds a reading; returns false if it was dropped as a repeat of a not-yet-refreshed value. */
    @Synchronized
    fun add(s: Sample): Boolean {
        if (spec.staleMs > 0 && s.rssi == lastRssi && s.timeMs - lastKeptMs < spec.staleMs) return false
        lastRssi = s.rssi
        lastKeptMs = s.timeMs
        samples += s
        if (samples.size > maxSamples) samples.subList(0, samples.size - maxSamples).clear()
        return true
    }

    @Synchronized
    fun addRange(r: RangeSample) {
        ranges += r
        if (ranges.size > maxSamples) ranges.subList(0, ranges.size - maxSamples).clear()
    }

    @Synchronized
    fun readings(): Int = samples.size

    @Synchronized
    fun rangeCount(): Int = ranges.size

    @Synchronized
    fun clear() {
        lastRssi = Int.MIN_VALUE
        lastKeptMs = Long.MIN_VALUE
        samples.clear()
        ranges.clear()
    }

    @Synchronized
    fun samples(): List<Sample> = samples.toList()

    @Synchronized
    fun rangeSamples(): List<RangeSample> = ranges.toList()

    /** Slow (tens of milliseconds): call it off the UI and render threads. */
    fun estimate(from: Vec3): LocateEstimate? = LocatorMath.estimate(samples(), rangeSamples(), from, spec)
}

/** Readings that share a spot and a facing direction, averaged. */
internal class Bin(val x: Double, val y: Double, val z: Double, val fx: Double, val fz: Double, val rssi: Double, val count: Int)

internal class RangeBin(val x: Double, val y: Double, val z: Double, val range: Double, val sd: Double)

/**
 * The estimator: a Bayesian grid search over source positions.
 *
 * For a candidate position each reading group should be about P0 − k·ln(distance) − B·body(angle),
 * where body(angle) is 0 when the phone faced the candidate and 1 when your body was between them.
 * P0, k and B are unknown; with Gaussian priors they are integrated out exactly. Shadowing is shared by
 * nearby spots (an exponential correlation over [LocatorSpec.shadowCorrM]), so readings bunched in one
 * place count once, not hundreds of times. Round-trip-time ranges add a heavy-tailed distance term.
 * The posterior over the grid gives the direction, its spread and the distance range.
 */
object LocatorMath {
    private const val MIN_DISTANCE = 0.3
    private const val STUDENT_NU = 4.0

    internal fun bins(samples: List<Sample>, spec: LocatorSpec): List<Bin> {
        var cell = spec.cellM
        while (true) {
            val b = binAt(samples, cell, spec)
            if (b.size <= spec.maxBins || cell > 8.0) return b
            cell *= 1.5
        }
    }

    private fun binAt(samples: List<Sample>, cell: Double, spec: LocatorSpec): List<Bin> {
        class Acc {
            var x = 0.0
            var y = 0.0
            var z = 0.0
            var fx = 0.0
            var fz = 0.0
            var r = 0.0
            var n = 0
        }
        val map = LinkedHashMap<Long, Acc>()
        for (s in samples) {
            val cx = floor(s.position.x / cell).toLong()
            val cz = floor(s.position.z / cell).toLong()
            val sector = sectorOf(s.facingX.toDouble(), s.facingZ.toDouble(), spec.sectors).toLong()
            val key = ((cx + 100_000) * 200_003 + (cz + 100_000)) * 16 + sector
            val a = map.getOrPut(key) { Acc() }
            a.x += s.position.x
            a.y += s.position.y
            a.z += s.position.z
            a.fx += s.facingX
            a.fz += s.facingZ
            a.r += s.rssi
            a.n++
        }
        return map.values.map { a ->
            val fl = hypot(a.fx, a.fz).takeIf { it > 1e-9 } ?: 1.0
            Bin(a.x / a.n, a.y / a.n, a.z / a.n, a.fx / fl, a.fz / fl, a.r / a.n, a.n)
        }
    }

    internal fun sectorOf(fx: Double, fz: Double, sectors: Int): Int {
        val a = atan2(fz, fx) + PI
        return (floor(a / (2 * PI) * sectors).toInt()).coerceIn(0, sectors - 1)
    }

    internal fun rangeBins(ranges: List<RangeSample>, spec: LocatorSpec): List<RangeBin> {
        val map = LinkedHashMap<Long, MutableList<RangeSample>>()
        for (r in ranges) {
            val cx = floor(r.position.x / spec.cellM).toLong()
            val cz = floor(r.position.z / spec.cellM).toLong()
            map.getOrPut((cx + 100_000) * 200_003 + (cz + 100_000)) { ArrayList() } += r
        }
        return map.values.map { g ->
            // The median shrugs off the odd reflection that comes back metres too long.
            val sorted = g.map { it.rangeM.toDouble() }.sorted()
            val med = sorted[sorted.size / 2]
            val noise = g.map { it.sdM.toDouble().coerceAtLeast(spec.rangeSdM) }.average()
            val sd = sqrt(noise * noise / g.size + spec.rangeBiasSdM * spec.rangeBiasSdM)
            RangeBin(
                g.map {
                    it.position.x.toDouble()
                }.average(),
                g.map { it.position.y.toDouble() }.average(),
                g.map { it.position.z.toDouble() }.average(),
                med,
                sd
            )
        }
    }

    /** Body-shadow shape: 0 facing the source, 1 facing directly away. */
    internal fun body(cosAngle: Double, shape: Double): Double = ((1.0 - cosAngle) / 2.0).coerceIn(0.0, 1.0).pow(shape)

    /**
     * Everything that doesn't depend on the candidate position: the readings whitened by the Cholesky
     * factor of their covariance (shadowing shared between spots plus per-group noise).
     */
    internal class Prepared(val bins: List<Bin>, val ranges: List<RangeBin>, val spec: LocatorSpec) {
        val m = bins.size
        val chol: DoubleArray = DoubleArray(m * m)
        val u = DoubleArray(m) // L⁻¹·1
        val zy = DoubleArray(m) // L⁻¹·y
        val uu: Double
        val uz: Double
        val zz: Double
        val mu = doubleArrayOf(spec.p0Mean, 10.0 * spec.exponentMean / ln(10.0), spec.bodyMean)
        val prec = doubleArrayOf(
            1 / (spec.p0Sd * spec.p0Sd),
            1 / (10.0 * spec.exponentSd / ln(10.0)).pow(2),
            1 / (spec.bodySd * spec.bodySd)
        )
        val meanY = if (m > 0) bins.sumOf { it.y * it.count } / bins.sumOf { it.count } else ranges.map { it.y }.average()

        init {
            val s2 = spec.shadowSd * spec.shadowSd
            for (i in 0 until m) {
                for (j in 0..i) {
                    val d = hypot(bins[i].x - bins[j].x, bins[i].z - bins[j].z)
                    var c = s2 * exp(-d / spec.shadowCorrM)
                    if (i == j) {
                        val nEff = min(bins[i].count, spec.fadingCap).toDouble()
                        c += spec.fadingSd * spec.fadingSd / nEff + spec.modelSd * spec.modelSd
                    }
                    chol[i * m + j] = c
                }
            }
            choleskyInPlace(chol, m)
            val ones = DoubleArray(m) { 1.0 }
            val ys = DoubleArray(m) { bins[it].rssi }
            forward(chol, m, ones, u)
            forward(chol, m, ys, zy)
            uu = dot(u, u)
            uz = dot(u, zy)
            zz = dot(zy, zy)
        }

        private val l = DoubleArray(m)
        private val h = DoubleArray(m)
        private val v = DoubleArray(m)
        private val w = DoubleArray(m)
        val lastParams = DoubleArray(3)

        /** Log marginal likelihood (up to a constant) of a source at (sx, sy, sz). Not thread-safe. */
        private val spotsX = (bins.map { it.x } + ranges.map { it.x }).toDoubleArray()
        private val spotsZ = (bins.map { it.z } + ranges.map { it.z }).toDoubleArray()

        /** Log prior: near where you've been is likelier than far away. */
        fun logPrior(sx: Double, sz: Double): Double {
            var best = Double.MAX_VALUE
            for (i in spotsX.indices) {
                val dx = sx - spotsX[i]
                val dz = sz - spotsZ[i]
                val d = dx * dx + dz * dz
                if (d < best) best = d
            }
            return -sqrt(best) / spec.nearbyPriorM
        }

        fun logLik(sx: Double, sy: Double, sz: Double): Double {
            var ll = 0.0
            if (m > 0) {
                for (i in 0 until m) {
                    val b = bins[i]
                    val dx = sx - b.x
                    val dz = sz - b.z
                    val dy = sy - b.y
                    val hd = hypot(dx, dz)
                    l[i] = ln(max(sqrt(hd * hd + dy * dy), MIN_DISTANCE))
                    val cosA = if (hd < 1e-6) 1.0 else (dx * b.fx + dz * b.fz) / hd
                    h[i] = body(cosA, spec.bodyShape)
                }
                forward(chol, m, l, v)
                forward(chol, m, h, w)
                // Design matrix columns for (P0, k, B): [1, −ln d, −body].
                val uv = dot(u, v)
                val uw = dot(u, w)
                val vv = dot(v, v)
                val vw = dot(v, w)
                val ww = dot(w, w)
                val vz = dot(v, zy)
                val wz = dot(w, zy)
                val p = doubleArrayOf(
                    uu + prec[0], -uv, -uw,
                    -uv, vv + prec[1], vw,
                    -uw, vw, ww + prec[2]
                )
                val b = doubleArrayOf(uz + prec[0] * mu[0], -vz + prec[1] * mu[1], -wz + prec[2] * mu[2])
                val logDet = solve3(p, b, lastParams)
                val bPb = b[0] * lastParams[0] + b[1] * lastParams[1] + b[2] * lastParams[2]
                ll += 0.5 * (bPb - logDet - zz)
            }
            for (r in ranges) {
                val d = sqrt((sx - r.x).pow(2) + (sy - r.y).pow(2) + (sz - r.z).pow(2))
                val e = (r.range - d - spec.rangeOffsetM) / r.sd
                ll -= (STUDENT_NU + 1) / 2 * ln(1 + e * e / STUDENT_NU) + ln(r.sd)
            }
            return ll
        }
    }

    fun estimate(samples: List<Sample>, ranges: List<RangeSample>, from: Vec3, spec: LocatorSpec): LocateEstimate? {
        val bins = bins(samples, spec)
        val rbins = rangeBins(ranges, spec)
        if (bins.size < 3 && rbins.isEmpty()) return null
        val prep = Prepared(bins, rbins, spec)
        val hs = spec.heightOffsets.map { prep.meanY + it }

        // Search area: around everywhere you've been, plus a margin (or the longest range heard).
        val xs = bins.map { it.x } + rbins.map { it.x } + from.x.toDouble()
        val zs = bins.map { it.z } + rbins.map { it.z } + from.z.toDouble()
        val margin = max(spec.marginM, (rbins.maxOfOrNull { it.range } ?: 0.0) + 3.0).coerceAtMost(40.0)
        val x0 = xs.min() - margin
        val x1 = xs.max() + margin
        val z0 = zs.min() - margin
        val z1 = zs.max() + margin
        val step = max(spec.coarseStepM, max(x1 - x0, z1 - z0) / 70.0)
        val nx = ((x1 - x0) / step).toInt() + 1
        val nz = ((z1 - z0) / step).toInt() + 1
        val midH = hs[hs.size / 2]

        val coarse = DoubleArray(nx * nz)
        for (ix in 0 until nx) {
            for (iz in 0 until nz) {
                val x = x0 + ix * step
                val z = z0 + iz * step
                coarse[ix * nz + iz] = prep.logLik(x, midH, z) + prep.logPrior(x, z)
            }
        }
        val best = coarse.max()
        val refineIdx = coarse.indices.filter { coarse[it] > best - 14.0 }.sortedByDescending { coarse[it] }.take(spec.refineCells).toSet()

        // Candidate points: x, z, y, log-weight (log-likelihood + log of the area each stands for).
        val px = ArrayList<Double>()
        val pz = ArrayList<Double>()
        val py = ArrayList<Double>()
        val pw = ArrayList<Double>()
        val ps = ArrayList<Double>() // the side of the square each point stands for
        val coarseArea = ln(step * step)
        for (i in coarse.indices) {
            if (i in refineIdx) continue
            px += x0 + (i / nz) * step
            pz += z0 + (i % nz) * step
            py += midH
            pw += coarse[i] + coarseArea
            ps += step
        }
        val div = spec.fineDivisions
        val fs = step / div
        val fineArea = ln(fs * fs)
        val lls = DoubleArray(hs.size)
        var bestFine = Double.NEGATIVE_INFINITY
        var bestParams = doubleArrayOf(prep.mu[0], prep.mu[1], prep.mu[2])
        for (i in refineIdx) {
            val cx = x0 + (i / nz) * step
            val cz = z0 + (i % nz) * step
            for (a in 0 until div) {
                for (b in 0 until div) {
                    val x = cx - step / 2 + (a + 0.5) * fs
                    val z = cz - step / 2 + (b + 0.5) * fs
                    var mx = Double.NEGATIVE_INFINITY
                    var wy = 0.0
                    for (k in hs.indices) {
                        lls[k] = prep.logLik(x, hs[k], z)
                        if (lls[k] > bestFine) {
                            bestFine = lls[k]
                            bestParams = prep.lastParams.copyOf()
                        }
                        mx = max(mx, lls[k])
                    }
                    var sum = 0.0
                    for (k in hs.indices) {
                        val e = exp(lls[k] - mx)
                        sum += e
                        wy += e * hs[k]
                    }
                    px += x
                    pz += z
                    py += wy / sum
                    ps += fs
                    pw += mx + ln(sum / hs.size) + fineArea + prep.logPrior(x, z)
                }
            }
        }

        val maxW = pw.max()
        val n = pw.size
        val wt = DoubleArray(n) { exp(pw[it] - maxW) }
        val total = wt.sum()
        var mx = 0.0
        var mz = 0.0
        var my = 0.0
        for (i in 0 until n) {
            wt[i] /= total
            mx += wt[i] * px[i]
            mz += wt[i] * pz[i]
            my += wt[i] * py[i]
        }
        var cxx = 0.0
        var czz = 0.0
        var cxz = 0.0
        for (i in 0 until n) {
            val dx = px[i] - mx
            val dz = pz[i] - mz
            cxx += wt[i] * dx * dx
            czz += wt[i] * dz * dz
            cxz += wt[i] * dx * dz
        }
        val tr = cxx + czz
        val det = cxx * czz - cxz * cxz
        val major = tr / 2 + sqrt(max(tr * tr / 4 - det, 0.0))

        // Direction and distance as seen from where you stand.
        val ux = from.x.toDouble()
        val uz = from.z.toDouble()
        val bearingBins = 72
        val hist = DoubleArray(bearingBins)
        val dist = DoubleArray(n)
        var within = 0.0
        for (i in 0 until n) {
            val dx = px[i] - ux
            val dz = pz[i] - uz
            dist[i] = hypot(dx, dz)
            if (dist[i] < 1.0) within += wt[i]
            val a = atan2(dz, dx)
            val bi = (floor((a + PI) / (2 * PI) * bearingBins).toInt()).coerceIn(0, bearingBins - 1)
            hist[bi] += wt[i]
        }
        // Mode of the smoothed histogram, then the circular mean within ±60° of it.
        var modeBin = 0
        var modeVal = -1.0
        for (b in 0 until bearingBins) {
            var s = 0.0
            for (k in -2..2) s += hist[(b + k + bearingBins) % bearingBins] * (3 - kotlin.math.abs(k))
            if (s > modeVal) {
                modeVal = s
                modeBin = b
            }
        }
        val modeAngle = -PI + (modeBin + 0.5) * 2 * PI / bearingBins
        var sx = 0.0
        var sz = 0.0
        for (i in 0 until n) {
            val a = atan2(pz[i] - uz, px[i] - ux)
            if (cos(a - modeAngle) > 0.5) {
                sx += wt[i] * cos(a)
                sz += wt[i] * sin(a)
            }
        }
        val bearing = if (hypot(sx, sz) > 1e-12) atan2(sz, sx) else modeAngle
        val centerBin = (floor((bearing + PI) / (2 * PI) * bearingBins).toInt()).coerceIn(0, bearingBins - 1)
        var mass = hist[centerBin]
        var halfBins = 0
        while (mass < 0.68 && halfBins < bearingBins / 2) {
            halfBins++
            mass += hist[(centerBin + halfBins) % bearingBins] + hist[(centerBin - halfBins + bearingBins) % bearingBins]
        }
        val spread = ((halfBins + 0.5) * 360.0 / bearingBins).coerceAtMost(180.0)

        val order = (0 until n).sortedBy { dist[it] }
        fun quantile(q: Double): Double {
            var c = 0.0
            for (i in order) {
                c += wt[i]
                if (c >= q) return dist[i]
            }
            return dist[order.last()]
        }

        val candidates = Candidates(px.toDoubleArray(), pz.toDoubleArray(), py.toDoubleArray(), ps.toDoubleArray(), wt)

        // The centre is the median along each axis: with few readings the posterior has a long tail out to
        // the edge of the search area, which would drag an average away from where the probability is.
        val centre = Vec3(weightedMedian(px, wt).toFloat(), my.toFloat(), weightedMedian(pz, wt).toFloat())
        return LocateEstimate(
            position = centre,
            from = from,
            direction = Vec3(cos(bearing).toFloat(), 0f, sin(bearing).toFloat()),
            spreadDeg = spread.toFloat(),
            distanceM = quantile(0.5).toFloat(),
            distanceLowM = quantile(0.16).toFloat(),
            distanceHighM = quantile(0.84).toFloat(),
            withinOneMetre = within.toFloat(),
            positionSdM = sqrt(major).toFloat(),
            readings = samples.size,
            ranges = ranges.size,
            rssiAt1m = bestParams[0].toFloat(),
            exponent = (bestParams[1] * ln(10.0) / 10.0).toFloat(),
            bodyLossDb = bestParams[2].toFloat(),
            heat = Heat.from(candidates),
            candidates = candidates
        )
    }

    private fun weightedMedian(v: List<Double>, w: DoubleArray): Double {
        val order = v.indices.sortedBy { v[it] }
        var c = 0.0
        for (i in order) {
            c += w[i]
            if (c >= 0.5) return v[i]
        }
        return v[order.last()]
    }

    // ---- small linear algebra ----

    /** Lower Cholesky factor in place (row-major, lower triangle used). */
    internal fun choleskyInPlace(a: DoubleArray, n: Int) {
        for (j in 0 until n) {
            var s = a[j * n + j]
            for (k in 0 until j) s -= a[j * n + k] * a[j * n + k]
            val d = sqrt(max(s, 1e-9))
            a[j * n + j] = d
            for (i in j + 1 until n) {
                var t = a[i * n + j]
                for (k in 0 until j) t -= a[i * n + k] * a[j * n + k]
                a[i * n + j] = t / d
            }
        }
    }

    /** Solves L·x = b for lower-triangular L. */
    internal fun forward(l: DoubleArray, n: Int, b: DoubleArray, x: DoubleArray) {
        for (i in 0 until n) {
            var s = b[i]
            val row = i * n
            for (k in 0 until i) s -= l[row + k] * x[k]
            x[i] = s / l[row + i]
        }
    }

    internal fun dot(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** Solves the symmetric positive-definite 3×3 system p·x = b; returns log det p. */
    internal fun solve3(p: DoubleArray, b: DoubleArray, x: DoubleArray): Double {
        val l00 = sqrt(p[0])
        val l10 = p[3] / l00
        val l20 = p[6] / l00
        val l11 = sqrt(max(p[4] - l10 * l10, 1e-12))
        val l21 = (p[7] - l20 * l10) / l11
        val l22 = sqrt(max(p[8] - l20 * l20 - l21 * l21, 1e-12))
        val y0 = b[0] / l00
        val y1 = (b[1] - l10 * y0) / l11
        val y2 = (b[2] - l20 * y0 - l21 * y1) / l22
        x[2] = y2 / l22
        x[1] = (y1 - l21 * x[2]) / l11
        x[0] = (y0 - l10 * x[1] - l20 * x[2]) / l00
        return 2 * (ln(l00) + ln(l11) + ln(l22))
    }
}
