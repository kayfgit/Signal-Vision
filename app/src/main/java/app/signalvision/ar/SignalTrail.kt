package app.signalvision.ar

/** One signal reading placed in the room. */
data class Orb(
    /** Where it's drawn: a little in front of where the phone was, so you see it straight away. */
    val position: Vec3,
    /** Where the phone was when it measured. */
    val measuredAt: Vec3,
    val rssi: Int,
    val timeMs: Long
)

/**
 * The readings taken while walking: each new reading of the tracked signal becomes an orb at the spot
 * where it was measured. Readings within [spacingMeters] of an existing orb update it instead of piling
 * up, so the trail stays even however long you stand still. [SourceModel] uses these to locate the
 * source. Thread-safe.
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

    companion object {
        /** Diagonal of the box around the points (how far you've walked around). */
        fun spreadOf(points: List<Vec3>): Float {
            if (points.isEmpty()) return 0f
            val min = Vec3(points.minOf { it.x }, points.minOf { it.y }, points.minOf { it.z })
            val max = Vec3(points.maxOf { it.x }, points.maxOf { it.y }, points.maxOf { it.z })
            return min.distanceTo(max)
        }
    }
}
