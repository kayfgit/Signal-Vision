package app.signalvision.ar

import kotlin.math.floor

/**
 * The surfaces around you as a cloud of dots: points ARCore found on walls, floor and furniture,
 * de-duplicated on a grid of [voxelMeters] so the same patch of wall isn't stored twice. Each dot has a
 * signal strength (0..1, or [UNKNOWN]) for colouring.
 *
 * Arrays are laid out for direct upload to the GPU. Not thread-safe: used on the render thread only.
 */
class SurfaceCloud(private val voxelMeters: Float = 0.06f, val capacity: Int = 40_000) {

    /** x, y, z of each dot. */
    val positions = FloatArray(capacity * 3)
    val strengths = FloatArray(capacity) { UNKNOWN }

    var count = 0
        private set

    /** Changes whenever dots are added or recoloured, so the renderer knows when to re-upload. */
    var version = 0
        private set

    private val occupied = HashMap<Long, Int>()

    /** Adds a dot unless its grid cell already has one (or the cloud is full). */
    fun add(x: Float, y: Float, z: Float): Boolean {
        if (count >= capacity) return false
        val key = key(x, y, z)
        if (occupied.containsKey(key)) return false
        occupied[key] = count
        positions[count * 3] = x
        positions[count * 3 + 1] = y
        positions[count * 3 + 2] = z
        strengths[count] = UNKNOWN
        count++
        version++
        return true
    }

    /** Sets every dot's strength from its position. */
    fun recolor(strengthAt: (Float, Float, Float) -> Float) {
        for (i in 0 until count) strengths[i] = strengthAt(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
        version++
    }

    fun clear() {
        occupied.clear()
        count = 0
        version++
    }

    private fun key(x: Float, y: Float, z: Float): Long {
        fun cell(v: Float) = (floor(v / voxelMeters).toLong() + OFFSET) and MASK
        return (cell(x) shl 42) or (cell(y) shl 21) or cell(z)
    }

    companion object {
        /** Strength of a dot with no estimate yet: drawn pale. */
        const val UNKNOWN = -1f
        private const val MASK = (1L shl 21) - 1
        private const val OFFSET = 1L shl 20
    }
}
