package app.signalvision.ar

import kotlin.math.floor

/**
 * How strong the tracked signal is (for colouring, 0..1) anywhere in the room. With a [fit] it's the
 * model's prediction everywhere; before that, only spots within [IDW_RADIUS_M] of a reading get a colour
 * (a distance-weighted average of nearby readings) and everything else stays [SurfaceCloud.UNKNOWN].
 */
class SignalField(val fit: SourceFit?, readings: List<Reading>) {

    // Readings bucketed on a grid as big as the search radius, so a lookup checks only 27 cells.
    private val grid = HashMap<Long, MutableList<Reading>>().apply {
        if (fit == null) {
            for (r in readings) {
                getOrPut(SurfaceCloud.cellKey(r.position.x, r.position.y, r.position.z, IDW_RADIUS_M)) { ArrayList() } += r
            }
        }
    }

    fun strengthAt(x: Float, y: Float, z: Float): Float {
        fit?.let { return SourceModel.displayStrength(it.predict(x, y, z)) }
        if (grid.isEmpty()) return SurfaceCloud.UNKNOWN
        val cx = floor(x / IDW_RADIUS_M).toLong()
        val cy = floor(y / IDW_RADIUS_M).toLong()
        val cz = floor(z / IDW_RADIUS_M).toLong()
        var weights = 0f
        var sum = 0f
        for (ix in -1L..1L) {
            for (iy in -1L..1L) {
                for (iz in -1L..1L) {
                    val bucket = grid[SurfaceCloud.cellKey(cx + ix, cy + iy, cz + iz)] ?: continue
                    for (r in bucket) {
                        val dx = r.position.x - x
                        val dy = r.position.y - y
                        val dz = r.position.z - z
                        val d2 = dx * dx + dy * dy + dz * dz
                        if (d2 > IDW_RADIUS_M * IDW_RADIUS_M) continue
                        val w = 1f / (d2 + 0.05f)
                        weights += w
                        sum += w * r.rssi
                    }
                }
            }
        }
        return if (weights == 0f) SurfaceCloud.UNKNOWN else SourceModel.displayStrength(sum / weights)
    }

    companion object {
        const val IDW_RADIUS_M = 1.2f
        val EMPTY = SignalField(null, emptyList())
    }
}
