package app.signalvision.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test messages from "The 1090 Megahertz Riddle". */
class AdsbTest {
    private val ident = Adsb.hexToBytes("8D4840D6202CC371C32CE0576098")
    private val even = Adsb.hexToBytes("8D40621D58C382D690C8AC2863A7")
    private val odd = Adsb.hexToBytes("8D40621D58C386435CC412692AD6")

    @Test
    fun `intact messages pass the CRC, a flipped bit fails`() {
        assertEquals(0, Adsb.crcRemainder(ident))
        assertEquals(0, Adsb.crcRemainder(even))
        val broken = ident.copyOf().also { it[5] = (it[5].toInt() xor 0x04).toByte() }
        assertTrue(Adsb.crcRemainder(broken) != 0)
        assertNull(Adsb.decode(broken))
    }

    @Test
    fun `callsign`() {
        val m = Adsb.decode(ident) as AdsbMessage.Identification
        assertEquals(0x4840D6, m.icao)
        assertEquals("KLM1023", m.callsign)
    }

    @Test
    fun `altitude and CPR fields`() {
        val e = Adsb.decode(even) as AdsbMessage.Position
        val o = Adsb.decode(odd) as AdsbMessage.Position
        assertEquals(0x40621D, e.icao)
        assertEquals(38000, e.altitudeFt)
        assertEquals(false, e.odd)
        assertEquals(true, o.odd)
        assertEquals(93000, e.latCpr)
        assertEquals(51372, e.lonCpr)
        assertEquals(74158, o.latCpr)
        assertEquals(50194, o.lonCpr)
    }

    @Test
    fun `global position from an even and odd pair`() {
        val e = Adsb.decode(even) as AdsbMessage.Position
        val o = Adsb.decode(odd) as AdsbMessage.Position
        val (lat, lon) = Adsb.globalPosition(e, o, newestOdd = false)!!
        assertEquals(52.25720, lat, 0.0001)
        assertEquals(3.91937, lon, 0.0001)
    }

    @Test
    fun `local position from one message and a nearby reference`() {
        val e = Adsb.decode(even) as AdsbMessage.Position
        val (lat, lon) = Adsb.localPosition(e, 52.258, 3.918)
        assertEquals(52.25720, lat, 0.0001)
        assertEquals(3.91937, lon, 0.0001)
    }

    @Test
    fun `longitude zones`() {
        assertEquals(59, Adsb.nl(0.0))
        assertEquals(36, Adsb.nl(52.2572))
        assertEquals(1, Adsb.nl(88.0))
    }
}
