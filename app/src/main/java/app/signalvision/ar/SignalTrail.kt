package app.signalvision.ar

import kotlin.math.pow

/** One signal reading placed in the room. */
data class Orb(
    /** Where it's drawn: a little in front of where the phone was, so you see it straight away. */
    val position: Vec3,
    /** Where the phone was when it measured. */
    val measuredAt: Vec3,
    val rssi: Int,
    val timeMs: Long
)

/** Where the signal was strongest among the places you walked. */
data class Peak(val position: Vec3, val rssi: Int, val samples: Int, val spreadMeters: Float)

/**
 * The AR heatmap: as you walk, each new reading of the tracked signal leaves a coloured orb in the room.
 * Readings taken within [spacingMeters] of an existing orb update it instead of piling up.
 *
 * The [peak] is a weighted average of the places you measured, weighted by received power, so it leans
 * towards where the signal was strongest. It can only point inside the area you walked: walking around
 * a source (not just towards it) gives the best estimate. Thread-safe.
 */
class SignalTrail(private val spacingMeters: Float = 0.35f, private val maxOrbs: Int = 400) {

    private val orbs = ArrayList<Orb>()

    @Synchronized
    fun orbs(): List<Orb> = orbs.toList()

    @Synchronized
    fun size(): Int = orbs.size

    /** Adds a reading; returns true if it made a new orb (false if it updated a nearby one). */
    @Synchronized
    fun add(measuredAt: Vec3, display: Vec3, rssi: Int, timeMs: Long): Boolean {
        val nearest = orbs.withIndex().minByOrNull { it.value.measuredAt.distanceTo(measuredAt) }
        if (nearest != null && nearest.value.measuredAt.distanceTo(measuredAt) < spacingMeters) {
            val o = nearest.value
            // Smooth repeated readings at the same spot: radio strength jumps around a lot.
            orbs[nearest.index] = o.copy(rssi = Math.round((o.rssi + rssi) / 2f), timeMs = timeMs)
            return false
        }
        orbs += Orb(display, measuredAt, rssi, timeMs)
        if (orbs.size > maxOrbs) orbs.removeAt(0)
        return true
    }

    @Synchronized
    fun clear() = orbs.clear()

    @Synchronized
    fun peak(): Peak? {
        if (orbs.size < MIN_ORBS) return null
        val spread = spreadOf(orbs.map { it.measuredAt })
        if (spread < MIN_SPREAD_METERS) return null
        val best = orbs.maxOf { it.rssi }
        var wx = 0f
        var wy = 0f
        var wz = 0f
        var total = 0f
        for (o in orbs) {
            // Relative received power: 3 dB weaker counts half as much, 10 dB weaker a tenth.
            val weight = 10f.pow((o.rssi - best) / 10f)
            wx += o.measuredAt.x * weight
            wy += o.measuredAt.y * weight
            wz += o.measuredAt.z * weight
            total += weight
        }
        return Peak(Vec3(wx / total, wy / total, wz / total), best, orbs.size, spread)
    }

    companion object {
        const val MIN_ORBS = 10
        const val MIN_SPREAD_METERS = 1.5f

        /** Diagonal of the box around the points (how far you've walked around). */
        fun spreadOf(points: List<Vec3>): Float {
            if (points.isEmpty()) return 0f
            val min = Vec3(points.minOf { it.x }, points.minOf { it.y }, points.minOf { it.z })
            val max = Vec3(points.maxOf { it.x }, points.maxOf { it.y }, points.maxOf { it.z })
            return min.distanceTo(max)
        }
    }
}
