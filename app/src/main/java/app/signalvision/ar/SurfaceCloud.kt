package app.signalvision.ar

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The surfaces around you as a cloud of dots: points ARCore found on walls, floor and furniture,
 * de-duplicated on a grid of [voxelMeters] so the same patch of wall isn't stored twice. Each dot has the
 * signal level expected there (dBm, or [UNKNOWN]) and the time it was found.
 *
 * Arrays are laid out for direct upload to the GPU, and the cloud tracks what changed since the last
 * upload. Not thread-safe: used on the render thread only.
 */
class SurfaceCloud(private val voxelMeters: Float = 0.06f, val capacity: Int = 40_000) {

    /** x, y, z of each dot. */
    val positions = FloatArray(capacity * 3)
    val levels = FloatArray(capacity) { UNKNOWN }

    /** When each dot was found (seconds on the renderer's clock), for the brief flash of newly mapped dots. */
    val births = FloatArray(capacity)

    var count = 0
        private set

    /** Dots whose positions are already on the GPU. */
    var positionsUploaded = 0
        private set

    /** Range of dots whose level changed since the last upload (empty when from >= to). */
    var dirtyFrom = 0
        private set
    var dirtyTo = 0
        private set

    private val occupied = HashSet<Long>()

    /** Adds a dot unless its grid cell already has one (or the cloud is full). */
    fun add(x: Float, y: Float, z: Float, timeSec: Float = 0f): Boolean {
        if (count >= capacity) return false
        if (!occupied.add(key(x, y, z))) return false
        positions[count * 3] = x
        positions[count * 3 + 1] = y
        positions[count * 3 + 2] = z
        levels[count] = UNKNOWN
        births[count] = timeSec
        markDirty(count, count + 1)
        count++
        return true
    }

    /** Sets the level of dots [from] until [to] from their positions. */
    fun recolor(from: Int = 0, to: Int = count, levelAt: (Float, Float, Float) -> Float) {
        val end = min(to, count)
        if (from >= end) return
        for (i in from until end) levels[i] = levelAt(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
        markDirty(from, end)
    }

    /** The strongest level of any dot, or [UNKNOWN] when no dot has one. */
    fun peakLevel(): Float {
        var peak = UNKNOWN
        for (i in 0 until count) if (levels[i] > peak) peak = levels[i]
        return peak
    }

    /** Called by the renderer once it has uploaded everything. */
    fun markUploaded() {
        positionsUploaded = count
        dirtyFrom = 0
        dirtyTo = 0
    }

    fun clear() {
        occupied.clear()
        count = 0
        markUploaded()
    }

    private fun markDirty(from: Int, to: Int) {
        if (dirtyFrom >= dirtyTo) {
            dirtyFrom = from
            dirtyTo = to
        } else {
            dirtyFrom = min(dirtyFrom, from)
            dirtyTo = max(dirtyTo, to)
        }
    }

    private fun key(x: Float, y: Float, z: Float): Long = cellKey(x, y, z, voxelMeters)

    companion object {
        /** Level of a dot with no estimate yet (far below any real signal): never lights up. */
        const val UNKNOWN = -999f
        private const val MASK = (1L shl 21) - 1
        private const val OFFSET = 1L shl 20

        /** A key for the grid cell of size [cell] holding (x, y, z). */
        fun cellKey(x: Float, y: Float, z: Float, cell: Float): Long = cellKey(
            floor(x / cell).toLong(),
            floor(y / cell).toLong(),
            floor(z / cell).toLong()
        )

        fun cellKey(cx: Long, cy: Long, cz: Long): Long =
            (((cx + OFFSET) and MASK) shl 42) or (((cy + OFFSET) and MASK) shl 21) or ((cz + OFFSET) and MASK)
    }
}
