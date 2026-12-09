package app.signalvision.extras

import kotlin.math.sqrt

/**
 * Finds ADS-B frames in 2 MS/s I/Q from an RTL-SDR tuned to 1090 MHz, like dump1090 does: every
 * frame starts with a fixed 8 µs preamble (pulses at 0, 1, 3.5 and 4.5 µs), then 112 bits of pulse
 * position modulation, one bit per µs (2 samples): a pulse in the first half is 1, in the second 0.
 * Only frames that pass the CRC are reported. The tail of each buffer is kept, so frames that span
 * two buffers are still found.
 */
class AdsbDemod(private val onFrame: (ByteArray) -> Unit) {

    private var carry = IntArray(0)

    /** Feeds raw rtl_tcp bytes (I, Q, I, Q…). */
    fun feed(iq: ByteArray, length: Int = iq.size) {
        val n = length / 2
        val mag = IntArray(carry.size + n)
        carry.copyInto(mag)
        for (k in 0 until n) mag[carry.size + k] = MAG[((iq[2 * k].toInt() and 0xFF) shl 8) or (iq[2 * k + 1].toInt() and 0xFF)]
        val end = scan(mag)
        carry = mag.copyOfRange(maxOf(end, mag.size - FRAME_SAMPLES), mag.size)
    }

    /** Scans magnitudes; returns the index where scanning stopped (frames starting later need more data). */
    fun scan(m: IntArray): Int {
        var j = 0
        val last = m.size - FRAME_SAMPLES
        while (j < last) {
            if (isPreamble(m, j)) {
                val frame = bitsAt(m, j + PREAMBLE_SAMPLES)
                if (Adsb.crcRemainder(frame) == 0) {
                    val df = (frame[0].toInt() and 0xFF) shr 3
                    if (df == 17 || df == 18) {
                        onFrame(frame)
                        j += FRAME_SAMPLES
                        continue
                    }
                }
            }
            j++
        }
        return maxOf(j, 0)
    }

    private fun isPreamble(m: IntArray, j: Int): Boolean {
        if (!(
                m[j] > m[j + 1] && m[j + 1] < m[j + 2] && m[j + 2] > m[j + 3] && m[j + 3] < m[j] &&
                    m[j + 4] < m[j] && m[j + 5] < m[j] && m[j + 6] < m[j] &&
                    m[j + 7] > m[j + 8] && m[j + 8] < m[j + 9] && m[j + 9] > m[j + 6]
                )
        ) {
            return false
        }
        val high = (m[j] + m[j + 2] + m[j + 7] + m[j + 9]) / 6
        if (m[j + 4] >= high || m[j + 5] >= high) return false
        for (k in 11..14) if (m[j + k] >= high) return false
        return true
    }

    private fun bitsAt(m: IntArray, start: Int): ByteArray {
        val out = ByteArray(14)
        for (i in 0 until 112) {
            if (m[start + 2 * i] > m[start + 2 * i + 1]) out[i / 8] = (out[i / 8].toInt() or (0x80 ushr (i % 8))).toByte()
        }
        return out
    }

    companion object {
        const val PREAMBLE_SAMPLES = 16
        const val FRAME_SAMPLES = PREAMBLE_SAMPLES + 224

        /** Magnitude of every (I, Q) byte pair, scaled to 0..~360. */
        private val MAG = IntArray(65536) { v ->
            val i = (v shr 8) - 127.5f
            val q = (v and 0xFF) - 127.5f
            (sqrt(i * i + q * q) * 2f).toInt()
        }
    }
}
