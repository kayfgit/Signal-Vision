package app.signalvision.extras

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RtlTcpTest {
    @Test
    fun `commands are one byte plus a big-endian int`() {
        assertArrayEquals(
            byteArrayOf(0x01, 0x40, 0xF8.toByte(), 0x14, 0x80.toByte()), // 1090 MHz = 0x40F81480
            RtlTcp.command(RtlTcp.SET_FREQUENCY, 1_090_000_000)
        )
        assertArrayEquals(byteArrayOf(0x02, 0x00, 0x1E, 0x84.toByte(), 0x80.toByte()), RtlTcp.command(RtlTcp.SET_SAMPLE_RATE, 2_000_000))
    }

    @Test
    fun `header names the tuner`() {
        val h = RtlTcp.parseHeader(
            byteArrayOf('R'.code.toByte(), 'T'.code.toByte(), 'L'.code.toByte(), '0'.code.toByte(), 0, 0, 0, 5, 0, 0, 0, 29)
        )
        assertEquals(RtlTcp.Header("R820T", 29), h)
        assertNull(RtlTcp.parseHeader(ByteArray(12)))
    }

    @Test
    fun `a tone above the tuned frequency lands right of centre`() {
        val n = 1024
        val rate = 2_000_000
        val offset = 250_000.0
        val iq = ByteArray(n * 2)
        for (k in 0 until n) {
            val ph = 2 * PI * offset * k / rate
            iq[2 * k] = (127.5 + 100 * cos(ph)).roundToInt().toByte()
            iq[2 * k + 1] = (127.5 + 100 * sin(ph)).roundToInt().toByte()
        }
        val s = IqSpectrum(n)
        val db = s.add(iq)
        val peak = db.indices.maxBy { db[it] }
        assertEquals(n / 2 + 128, peak)
        assertEquals(1_090_250_000.0, s.frequencyOf(peak, 1_090_000_000, rate), 1.0)
    }
}
