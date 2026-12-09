package app.signalvision.ar

import app.signalvision.log.LocalFrame
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ties the AR world to the real one, so map positions (cameras, logged signals) can be drawn in the
 * camera view.
 *
 * ARCore's world has a known "up" but an arbitrary heading, and it knows exactly how the phone moved
 * but not where on Earth it is. So:
 * - **Heading**: each compass reading is compared with where the phone points in the AR world; the
 *   difference (the yaw offset) is averaged on the circle, so 359° and 1° average to 0°.
 * - **Position**: every GPS fix says "the phone was at this AR position when it was here". Each one
 *   implies where a fixed reference point sits in the AR world; those are averaged (weighted by GPS
 *   accuracy), so GPS jitter cancels out the longer you use it while ARCore keeps the motion exact.
 *
 * Thread-safe: headings and fixes arrive on the main thread, positions are read on the GL thread.
 */
class GeoAnchor(private val maxFixes: Int = 40, private val maxAgeMs: Long = 120_000L) {

    private class Fix(val lat: Double, val lon: Double, val world: Vec3, val weight: Float, val timeMs: Long)

    private val fixes = ArrayDeque<Fix>()
    private var sumSin = 0.0
    private var sumCos = 0.0
    private var headings = 0

    /** AR heading minus compass heading, degrees in -180..180, or null until there are enough readings. */
    @get:Synchronized
    val yawOffsetDeg: Float?
        get() = if (headings < MIN_HEADINGS) null else Math.toDegrees(atan2(sumSin, sumCos)).toFloat()

    /** How much the compass readings disagree (circular standard deviation, degrees). */
    @get:Synchronized
    val headingSpreadDeg: Float?
        get() {
            if (headings < MIN_HEADINGS) return null
            val r = hypot(sumSin, sumCos).coerceIn(1e-9, 1.0)
            return Math.toDegrees(sqrt(-2.0 * ln(r))).toFloat()
        }

    /** Number of usable GPS fixes. */
    @get:Synchronized
    val fixCount: Int get() = fixes.size

    /** A compass reading ([compassDeg], from north, clockwise) taken while the camera looked along [forward]. */
    @Synchronized
    fun addHeading(compassDeg: Float, forward: Vec3) {
        if (hypot(forward.x, forward.z) < MIN_HORIZONTAL) return // looking at the floor or ceiling
        val worldDeg = Math.toDegrees(atan2(forward.x.toDouble(), -forward.z.toDouble()))
        val off = Math.toRadians(worldDeg - compassDeg)
        headings++
        // Plain average to start with, then a running average that follows slow drift.
        val a = maxOf(1.0 / headings, HEADING_ALPHA)
        sumSin = sumSin * (1 - a) + sin(off) * a
        sumCos = sumCos * (1 - a) + cos(off) * a
    }

    /** A GPS fix, with where the phone was in the AR world at that moment. */
    @Synchronized
    fun addFix(lat: Double, lon: Double, accuracyM: Float, world: Vec3, timeMs: Long) {
        if (accuracyM > MAX_ACCURACY_M) return
        val acc = accuracyM.coerceAtLeast(MIN_ACCURACY_M)
        fixes.addLast(Fix(lat, lon, world, 1f / (acc * acc), timeMs))
        while (fixes.size > maxFixes || (fixes.isNotEmpty() && timeMs - fixes.first().timeMs > maxAgeMs)) fixes.removeFirst()
    }

    /** Where ([lat], [lon]) is in the AR world, at height [y]; null until there's a fix and a heading. */
    @Synchronized
    fun toWorld(lat: Double, lon: Double, y: Float): Vec3? {
        val offset = yawOffsetDeg ?: return null
        if (fixes.isEmpty()) return null
        val ref = fixes.last()
        val frame = LocalFrame(ref.lat, ref.lon)
        val d = Math.toRadians(offset.toDouble())
        val c = cos(d).toFloat()
        val s = sin(d).toFloat()
        // Where the reference point (ref.lat, ref.lon) sits in the AR world, by every fix.
        var ox = 0f
        var oz = 0f
        var wsum = 0f
        for (f in fixes) {
            val e = frame.eastOf(f.lon)
            val n = frame.northOf(f.lat)
            ox += (f.world.x - (e * c + n * s)) * f.weight
            oz += (f.world.z - (e * s - n * c)) * f.weight
            wsum += f.weight
        }
        ox /= wsum
        oz /= wsum
        val e = frame.eastOf(lon)
        val n = frame.northOf(lat)
        return Vec3(ox + e * c + n * s, y, oz + e * s - n * c)
    }

    @Synchronized
    fun clear() {
        fixes.clear()
        sumSin = 0.0
        sumCos = 0.0
        headings = 0
    }

    companion object {
        const val MIN_HEADINGS = 10
        const val HEADING_ALPHA = 0.02
        const val MIN_HORIZONTAL = 0.5f
        const val MAX_ACCURACY_M = 40f
        const val MIN_ACCURACY_M = 3f
    }
}
