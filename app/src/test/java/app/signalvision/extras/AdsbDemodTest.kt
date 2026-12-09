package app.signalvision.extras

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdsbDemodTest {
    private val ident = Adsb.hexToBytes("8D4840D6202CC371C32CE0576098")
    private val even = Adsb.hexToBytes("8D40621D58C382D690C8AC2863A7")
    private val odd = Adsb.hexToBytes("8D40621D58C386435CC412692AD6")

    /** I/Q bytes for a frame as the dongle would see it at 2 MS/s: pulses as a strong carrier, gaps as near-silence. */
    private fun iqFor(frame: ByteArray, leadSamples: Int = 50, tailSamples: Int = 50): ByteArray {
        val pulses = ArrayList<Boolean>()
        repeat(leadSamples) { pulses += false }
        val preamble = BooleanArray(16).also { for (i in intArrayOf(0, 2, 7, 9)) it[i] = true }
        preamble.forEach { pulses += it }
        for (i in 0 until 112) {
            val bit = (frame[i / 8].toInt() shr (7 - i % 8)) and 1 == 1
            pulses += bit
            pulses += !bit
        }
        repeat(tailSamples) { pulses += false }
        val out = ByteArray(pulses.size * 2)
        pulses.forEachIndexed { k, on ->
            out[2 * k] = (if (on) 127 + 90 else 127 + 3).toByte()
            out[2 * k + 1] = (if (on) 127 + 60 else 127 - 2).toByte()
        }
        return out
    }

    @Test
    fun `finds a frame in clean samples`() {
        val found = ArrayList<ByteArray>()
        AdsbDemod { found += it }.feed(iqFor(ident))
        assertEquals(1, found.size)
        assertArrayEquals(ident, found[0])
    }

    @Test
    fun `finds a frame split across two buffers`() {
        val found = ArrayList<ByteArray>()
        val d = AdsbDemod { found += it }
        val iq = iqFor(ident)
        val cut = 2 * 150 // in the middle of the data bits
        d.feed(iq.copyOfRange(0, cut))
        d.feed(iq.copyOfRange(cut, iq.size))
        assertEquals(1, found.size)
        assertArrayEquals(ident, found[0])
    }

    @Test
    fun `noise gives nothing`() {
        val rnd = kotlin.random.Random(3)
        val found = ArrayList<ByteArray>()
        AdsbDemod { found += it }.feed(ByteArray(400_000) { (127 + rnd.nextInt(-20, 20)).toByte() })
        assertEquals(0, found.size)
    }

    @Test
    fun `aircraft table builds callsign, altitude and position`() {
        val t = AircraftTable()
        t.add(Adsb.decode(ident)!!, 0L)
        t.add(Adsb.decode(odd)!!, 1_000L)
        t.add(Adsb.decode(even)!!, 3_000L)
        val list = t.snapshot(3_000L)
        val klm = list.first { it.icaoHex == "4840D6" }
        assertEquals("KLM1023", klm.callsign)
        val plane = list.first { it.icaoHex == "40621D" }
        assertEquals(38000, plane.altitudeFt)
        assertEquals(52.25720, plane.lat!!, 0.0001)
        assertEquals(3.91937, plane.lon!!, 0.0001)
        assertEquals(2, plane.messages)
    }

    @Test
    fun `a single position needs the phone's location, and old aircraft are forgotten`() {
        val t = AircraftTable()
        t.add(Adsb.decode(even)!!, 0L)
        assertNull(t.snapshot(0L).single().lat)
        t.add(Adsb.decode(even)!!, 1_000L, 52.258, 3.918)
        assertEquals(52.25720, t.snapshot(1_000L).single().lat!!, 0.0001)
        assertEquals(0, t.snapshot(100_000L).size)
    }
}
