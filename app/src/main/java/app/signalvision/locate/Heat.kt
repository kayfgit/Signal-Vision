package app.signalvision.locate

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where the source probably is, as a map of the floor plan for the AR view's glow: each square holds a
 * glow level from 0 (unlikely) to 1 (most likely).
 *
 * The levels follow the probability mass, not just its peak: the squares that together hold the most
 * likely 50% of it glow at least half-bright, fading to nothing at the 90% line, and the very peak glows
 * brightest. So a confident estimate lights a small spot and an unsure one a wide, dim area, instead of
 * always a same-sized blob somewhere.
 *
 * Heights aren't mapped per square (the readings say little about height): [heightY] and [heightSdM]
 * give the likely height of the source and how sure that is.
 */
class Heat(
    val x0: Float,
    val z0: Float,
    val cellM: Float,
    val nx: Int,
    val nz: Int,
    /** Glow levels 0..255, square (ix, iz) at [ix + iz·nx]. */
    val levels: ByteArray,
    val heightY: Float,
    val heightSdM: Float
) {
    /** The glow level 0..1 of the square holding (x, z). */
    fun level(x: Float, z: Float): Float {
        val ix = floor((x - x0) / cellM).toInt()
        val iz = floor((z - z0) / cellM).toInt()
        if (ix !in 0 until nx || iz !in 0 until nz) return 0f
        return (levels[ix + iz * nx].toInt() and 0xFF) / 255f
    }

    /** The area that glows at least [min] bright, square metres. */
    fun areaAbove(min: Float): Float = levels.count { (it.toInt() and 0xFF) / 255f >= min } * cellM * cellM

    companion object {
        const val MAX_SIDE = 192
        const val MIN_CELL_M = 0.2f

        /**
         * From the locator's weighted candidate positions: centre ([px], [pz]), the side of the square
         * each stands for ([side]) and its probability ([weight], summing to 1); [py] their heights.
         */
        fun from(px: DoubleArray, pz: DoubleArray, py: DoubleArray, side: DoubleArray, weight: DoubleArray): Heat? {
            val n = px.size
            if (n == 0) return null
            var minX = Double.MAX_VALUE
            var maxX = -Double.MAX_VALUE
            var minZ = Double.MAX_VALUE
            var maxZ = -Double.MAX_VALUE
            for (i in 0 until n) {
                minX = min(minX, px[i] - side[i] / 2)
                maxX = max(maxX, px[i] + side[i] / 2)
                minZ = min(minZ, pz[i] - side[i] / 2)
                maxZ = max(maxZ, pz[i] + side[i] / 2)
            }
            val cell = max(MIN_CELL_M.toDouble(), max(maxX - minX, maxZ - minZ) / MAX_SIDE)
            val nx = min(MAX_SIDE, ceil((maxX - minX) / cell).toInt().coerceAtLeast(1))
            val nz = min(MAX_SIDE, ceil((maxZ - minZ) / cell).toInt().coerceAtLeast(1))

            // Probability per square metre, spread over the square each candidate stands for.
            val density = DoubleArray(nx * nz)
            for (i in 0 until n) {
                val w = weight[i]
                if (w <= 0.0) continue
                val h = side[i] / 2
                val ix0 = ceil((px[i] - h - minX) / cell - 0.5).toInt().coerceAtLeast(0)
                val ix1 = floor((px[i] + h - minX) / cell - 0.5).toInt().coerceAtMost(nx - 1)
                val iz0 = ceil((pz[i] - h - minZ) / cell - 0.5).toInt().coerceAtLeast(0)
                val iz1 = floor((pz[i] + h - minZ) / cell - 0.5).toInt().coerceAtMost(nz - 1)
                if (ix0 > ix1 || iz0 > iz1) {
                    // Smaller than a square: all of it goes to the nearest one.
                    val ix = floor((px[i] - minX) / cell).toInt().coerceIn(0, nx - 1)
                    val iz = floor((pz[i] - minZ) / cell).toInt().coerceIn(0, nz - 1)
                    density[ix + iz * nx] += w / (cell * cell)
                    continue
                }
                val d = w / (side[i] * side[i])
                for (iz in iz0..iz1) for (ix in ix0..ix1) density[ix + iz * nx] += d
            }
            val smooth = blur(blur(density, nx, nz), nx, nz)

            val levels = glowLevels(smooth, cell * cell)

            var my = 0.0
            var total = 0.0
            for (i in 0 until n) {
                my += weight[i] * py[i]
                total += weight[i]
            }
            if (total <= 0.0) return null
            my /= total
            var vy = 0.0
            for (i in 0 until n) vy += weight[i] * (py[i] - my) * (py[i] - my)
            vy /= total
            return Heat(
                minX.toFloat(),
                minZ.toFloat(),
                cell.toFloat(),
                nx,
                nz,
                ByteArray(nx * nz) { (levels[it] * 255).roundToInt().coerceIn(0, 255).toByte() },
                my.toFloat(),
                // Even a sure height is only known to about half a metre.
                sqrt(vy + HEIGHT_FLOOR_SD * HEIGHT_FLOOR_SD).toFloat()
            )
        }

        private const val HEIGHT_FLOOR_SD = 0.5

        /** 0..1 per square: half-bright inside the most likely 50%, fading out at 90%, brightest at the peak. */
        internal fun glowLevels(density: DoubleArray, cellArea: Double): FloatArray {
            val total = density.sum() * cellArea
            val out = FloatArray(density.size)
            if (total <= 0.0) return out
            val sorted = density.sortedArrayDescending()
            var cum = 0.0
            var t50 = sorted[0]
            var t90 = sorted[0]
            var found50 = false
            for (d in sorted) {
                cum += d * cellArea
                if (!found50 && cum >= 0.5 * total) {
                    t50 = d
                    found50 = true
                }
                if (cum >= 0.9 * total) {
                    t90 = d
                    break
                }
            }
            val peak = sorted[0]
            for (i in density.indices) {
                val d = density[i]
                out[i] = (0.6 * smoothstep(t90, t50, d) + 0.4 * smoothstep(t50, peak, d)).toFloat()
            }
            return out
        }

        private fun smoothstep(e0: Double, e1: Double, x: Double): Double {
            if (e1 <= e0) return if (x >= e1) 1.0 else 0.0
            val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0)
            return t * t * (3 - 2 * t)
        }

        /** One pass of a 1-2-1 blur along both axes (edges repeat). */
        private fun blur(a: DoubleArray, nx: Int, nz: Int): DoubleArray {
            val tmp = DoubleArray(a.size)
            for (iz in 0 until nz) {
                for (ix in 0 until nx) {
                    val l = a[max(ix - 1, 0) + iz * nx]
                    val r = a[min(ix + 1, nx - 1) + iz * nx]
                    tmp[ix + iz * nx] = (l + 2 * a[ix + iz * nx] + r) / 4
                }
            }
            val out = DoubleArray(a.size)
            for (iz in 0 until nz) {
                for (ix in 0 until nx) {
                    val u = tmp[ix + max(iz - 1, 0) * nx]
                    val d = tmp[ix + min(iz + 1, nz - 1) * nx]
                    out[ix + iz * nx] = (u + 2 * tmp[ix + iz * nx] + d) / 4
                }
            }
            return out
        }
    }
}
