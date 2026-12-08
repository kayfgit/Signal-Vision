package app.signalvision.detect

import kotlin.math.sqrt

/** How a spot looks to the camera. Night-vision IR LEDs (850 nm) show up white or purple-pink. */
enum class SpotColor { WHITE, PURPLE, COLORED }

/**
 * A small bright spot in one frame. Coordinates are normalised (0..1) in the camera buffer's own
 * orientation; [size] is the spot's diameter as a fraction of the frame width.
 */
data class Spot(val x: Float, val y: Float, val size: Float, val peak: Int, val contrast: Int, val area: Int, val color: SpotColor)

enum class Sensitivity(val label: String, val sigma: Float, val minContrast: Int) {
    LOW("Low", 6f, 100),
    NORMAL("Normal", 4.5f, 70),
    HIGH("High", 3.5f, 45)
}

/**
 * Finds small, bright, isolated, roughly round spots in a [Frame].
 *
 * 1. Threshold adapts to the scene: well above the frame's average brightness and its spread.
 * 2. Bright pixels are grouped into connected blobs.
 * 3. Blobs that are too big (lamps, windows, screens), stretched (edges, lines), not much brighter
 *    than their surroundings, or surrounded by other bright pixels are dropped.
 * 4. Each survivor is classified by colour.
 */
class SpotDetector(@Volatile var sensitivity: Sensitivity = Sensitivity.NORMAL) {

    fun detect(frame: Frame): List<Spot> {
        val w = frame.width
        val h = frame.height
        val n = w * h
        val s = sensitivity

        var sum = 0L
        var sumSq = 0L
        for (i in 0 until n) {
            val v = frame.y[i].toInt() and 0xFF
            sum += v
            sumSq += v * v
        }
        val mean = sum.toDouble() / n
        val std = sqrt((sumSq.toDouble() / n - mean * mean).coerceAtLeast(0.0))
        val threshold = maxOf(mean + s.sigma * std, mean + s.minContrast, MIN_PEAK.toDouble())
            .coerceAtMost(MAX_THRESHOLD.toDouble()).toInt()

        val maxArea = maxOf(4, (n * MAX_AREA_FRACTION).toInt())
        val maxSide = maxOf(3, w / 20)
        val visited = BooleanArray(n)
        val stack = IntArray(n)
        val spots = ArrayList<Spot>()

        for (start in 0 until n) {
            if (visited[start] || (frame.y[start].toInt() and 0xFF) < threshold) continue
            // Flood-fill one blob (4-connected), tracking its bounding box and brightest pixel.
            var top = 0
            stack[top++] = start
            visited[start] = true
            var area = 0
            var minX = w
            var maxX = -1
            var minY = h
            var maxY = -1
            var peak = 0
            var sx = 0L
            var sy = 0L
            while (top > 0) {
                val p = stack[--top]
                val px = p % w
                val py = p / w
                area++
                sx += px
                sy += py
                if (px < minX) minX = px
                if (px > maxX) maxX = px
                if (py < minY) minY = py
                if (py > maxY) maxY = py
                val value = frame.y[p].toInt() and 0xFF
                if (value > peak) peak = value
                if (px > 0) top = push(frame, visited, stack, top, p - 1, threshold)
                if (px < w - 1) top = push(frame, visited, stack, top, p + 1, threshold)
                if (py > 0) top = push(frame, visited, stack, top, p - w, threshold)
                if (py < h - 1) top = push(frame, visited, stack, top, p + w, threshold)
            }

            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (area > maxArea || bw > maxSide || bh > maxSide) continue
            if (maxOf(bw, bh) > 2.5f * minOf(bw, bh) + 1) continue // stretched: an edge or a line
            if (area < 0.35f * bw * bh) continue // ragged, not a compact spot

            // Surroundings: a ring around the blob must be clearly darker and mostly not bright.
            val margin = maxOf(2, maxOf(bw, bh) / 2 + 1)
            var ringSum = 0L
            var ringCount = 0
            var ringBright = 0
            for (yy in maxOf(0, minY - margin - RING_WIDTH)..minOf(h - 1, maxY + margin + RING_WIDTH)) {
                for (xx in maxOf(0, minX - margin - RING_WIDTH)..minOf(w - 1, maxX + margin + RING_WIDTH)) {
                    val inside = xx >= minX - margin && xx <= maxX + margin && yy >= minY - margin && yy <= maxY + margin
                    if (inside) continue
                    val v = frame.luma(xx, yy)
                    ringSum += v
                    ringCount++
                    if (v >= threshold) ringBright++
                }
            }
            if (ringCount == 0) continue
            val ringMean = (ringSum / ringCount).toInt()
            val contrast = peak - ringMean
            if (contrast < s.minContrast) continue
            if (ringBright > ringCount * 0.15f) continue

            spots += Spot(
                x = (sx.toFloat() / area + 0.5f) / w,
                y = (sy.toFloat() / area + 0.5f) / h,
                size = maxOf(bw, bh).toFloat() / w,
                peak = peak,
                contrast = contrast,
                area = area,
                color = colorOf(frame, minX, maxX, minY, maxY)
            )
        }
        return spots.sortedByDescending { it.contrast }.take(MAX_SPOTS)
    }

    private fun push(frame: Frame, visited: BooleanArray, stack: IntArray, top: Int, p: Int, threshold: Int): Int {
        if (visited[p] || (frame.y[p].toInt() and 0xFF) < threshold) return top
        visited[p] = true
        stack[top] = p
        return top + 1
    }

    /** Average colour of the blob plus a 1-pixel halo (the centre of a bright spot is often clipped white). */
    private fun colorOf(frame: Frame, minX: Int, maxX: Int, minY: Int, maxY: Int): SpotColor {
        var su = 0
        var sv = 0
        var c = 0
        for (yy in maxOf(0, minY - 1)..minOf(frame.height - 1, maxY + 1)) {
            for (xx in maxOf(0, minX - 1)..minOf(frame.width - 1, maxX + 1)) {
                su += frame.cb(xx, yy) - 128
                sv += frame.cr(xx, yy) - 128
                c++
            }
        }
        val du = su.toFloat() / c
        val dv = sv.toFloat() / c
        return when {
            du > PURPLE_MIN && dv > PURPLE_MIN -> SpotColor.PURPLE

            // blue + red together
            sqrt(du * du + dv * dv) < WHITE_MAX_SATURATION -> SpotColor.WHITE

            else -> SpotColor.COLORED
        }
    }

    companion object {
        const val MIN_PEAK = 120
        const val MAX_THRESHOLD = 250
        const val MAX_AREA_FRACTION = 0.002f
        const val MAX_SPOTS = 30
        const val RING_WIDTH = 2
        const val PURPLE_MIN = 6f
        const val WHITE_MAX_SATURATION = 14f
    }
}
