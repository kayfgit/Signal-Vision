package app.signalvision.detect

import kotlin.random.Random

/** Builds fake camera frames for tests: a background plus painted spots, blobs and lines. */
class FrameBuilder(val width: Int = 320, val height: Int = 240, background: Int = 25, noise: Int = 6, seed: Int = 1) {
    private val y = IntArray(width * height)
    private val u = IntArray(width * height) { 128 }
    private val v = IntArray(width * height) { 128 }

    init {
        val rnd = Random(seed)
        for (i in y.indices) y[i] = (background + rnd.nextInt(-noise, noise + 1)).coerceIn(0, 255)
    }

    /** A round spot of [radius] px. [du]/[dv] tint it (e.g. +20/+20 purple, 0/+60 red). */
    fun spot(cx: Int, cy: Int, radius: Int = 1, value: Int = 255, du: Int = 0, dv: Int = 0) = apply {
        for (yy in cy - radius - 1..cy + radius + 1) {
            for (xx in cx - radius - 1..cx + radius + 1) {
                if (xx !in 0 until width || yy !in 0 until height) continue
                val d2 = (xx - cx) * (xx - cx) + (yy - cy) * (yy - cy)
                val i = yy * width + xx
                if (d2 <= radius * radius) y[i] = value
                if (d2 <= (radius + 1) * (radius + 1)) {
                    u[i] = (128 + du).coerceIn(0, 255)
                    v[i] = (128 + dv).coerceIn(0, 255)
                }
            }
        }
    }

    fun rect(x0: Int, y0: Int, x1: Int, y1: Int, value: Int = 255) = apply {
        for (yy in y0..y1) for (xx in x0..x1) y[yy * width + xx] = value
    }

    fun build() = Frame(
        width,
        height,
        ByteArray(y.size) { y[it].toByte() },
        ByteArray(u.size) { u[it].toByte() },
        ByteArray(v.size) { v[it].toByte() }
    )
}
