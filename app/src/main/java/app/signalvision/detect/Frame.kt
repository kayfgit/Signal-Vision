package app.signalvision.detect

import java.nio.ByteBuffer

/**
 * A small camera frame for spot detection: brightness (Y) and colour (U = blue-difference,
 * V = red-difference) for every pixel of a downsampled grid. Values are 0..255; U and V are
 * centred on 128.
 */
class Frame(val width: Int, val height: Int, val y: ByteArray, val u: ByteArray, val v: ByteArray) {
    init {
        require(y.size == width * height && u.size == y.size && v.size == y.size) { "plane sizes must be width*height" }
    }

    fun luma(x: Int, y: Int): Int = this.y[y * width + x].toInt() and 0xFF
    fun cb(x: Int, y: Int): Int = u[y * width + x].toInt() and 0xFF
    fun cr(x: Int, y: Int): Int = v[y * width + x].toInt() and 0xFF

    companion object {
        /**
         * Builds a frame from YUV_420_888 planes (as CameraX delivers them), shrinking it so it is at
         * most [maxWidth] wide. Brightness keeps the *maximum* of each block, so a tiny LED that covers
         * only one or two camera pixels survives the downsampling instead of being averaged away.
         */
        fun fromYuv420(
            srcWidth: Int,
            srcHeight: Int,
            yPlane: ByteBuffer,
            yRowStride: Int,
            yPixelStride: Int,
            uPlane: ByteBuffer,
            vPlane: ByteBuffer,
            uvRowStride: Int,
            uvPixelStride: Int,
            maxWidth: Int = 320
        ): Frame {
            val f = maxOf(1, (srcWidth + maxWidth - 1) / maxWidth)
            val w = srcWidth / f
            val h = srcHeight / f
            val outY = ByteArray(w * h)
            val outU = ByteArray(w * h)
            val outV = ByteArray(w * h)
            for (oy in 0 until h) {
                val sy0 = oy * f
                for (ox in 0 until w) {
                    val sx0 = ox * f
                    var max = 0
                    for (dy in 0 until f) {
                        val row = (sy0 + dy) * yRowStride
                        for (dx in 0 until f) {
                            val value = yPlane.get(row + (sx0 + dx) * yPixelStride).toInt() and 0xFF
                            if (value > max) max = value
                        }
                    }
                    val i = oy * w + ox
                    outY[i] = max.toByte()
                    val ci = (sy0 / 2) * uvRowStride + (sx0 / 2) * uvPixelStride
                    outU[i] = uPlane.get(ci)
                    outV[i] = vPlane.get(ci)
                }
            }
            return Frame(w, h, outY, outU, outV)
        }
    }
}
