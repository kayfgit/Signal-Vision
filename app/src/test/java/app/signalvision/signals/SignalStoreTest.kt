package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalStoreTest {
    private val vendors = VendorDb.parse("oui\t4419B6\tHikvision\tCAMERA\nbt\t038F\tXiaomi\tMIXED")
    private fun wifi(mac: String, name: String?, rssi: Int, t: Long) = Observation(SignalKind.WIFI, mac, name, rssi, t)
    private fun ble(mac: String, name: String?, rssi: Int, t: Long, public: Boolean? = null, ids: List<Int> = emptyList()) =
        Observation(SignalKind.BLE, mac, name, rssi, t, companyIds = ids, addressIsPublic = public)

    @Test fun strongestFirstWithCameraFlags() {
        val s = SignalStore(vendors)
        s.add(wifi("00:11:22:33:44:55", "Home", -40, 1000))
        s.add(wifi("44:19:B6:00:00:01", "Casa", -80, 1000))
        s.add(wifi("00:11:22:33:44:66", "Neighbour", -70, 1000))
        val list = s.snapshot(2000)
        assertEquals(listOf("Home", "Neighbour", "Casa"), list.map { it.name })
        assertEquals(Suspicion.LIKELY, list.last().assessment.level)
    }

    @Test fun marksTheConnectedNetworkAndGivesTheLatestReading() {
        val s = SignalStore(vendors)
        s.add(wifi("00:11:22:33:44:55", "Home", -40, 1000))
        s.add(wifi("00:11:22:33:44:55", "Home", -45, 2000))
        s.add(wifi("00:11:22:33:44:66", "Neighbour", -70, 1000))
        s.setConnected("00-11-22-33-44-55")
        assertEquals(listOf(true, false), s.snapshot(2500).map { it.connected })
        assertEquals(RssiSample(2000, -45), s.latest(SignalStore.idOf(SignalKind.WIFI, "00:11:22:33:44:55")))
    }

    @Test fun smoothsAndKeepsHistory() {
        val s = SignalStore(vendors)
        s.add(ble("C0:00:00:00:00:01", "Tag", -60, 0))
        s.add(ble("C0:00:00:00:00:01", null, -80, 100))
        val src = s.snapshot(200).single()
        assertEquals(-80, src.rssi)
        assertEquals(-66f, src.smoothedRssi, 0.01f)
        assertEquals("Tag", src.name) // name kept when a later packet has none
        assertEquals(2, s.history(src.id).size)
    }

    @Test fun repeatedCachedWifiResultsAreIgnored() {
        val s = SignalStore(vendors)
        s.add(wifi("00:11:22:33:44:55", "Home", -50, 1000))
        s.add(wifi("00:11:22:33:44:55", "Home", -50, 1000))
        assertEquals(1, s.history(SignalStore.idOf(SignalKind.WIFI, "00:11:22:33:44:55")).size)
    }

    @Test fun saysWhetherAReadingCountedAndDescribesOneSource() {
        val s = SignalStore(vendors)
        assertTrue(s.add(wifi("44:19:b6:00:00:01", "Garage", -60, 1000)))
        assertFalse(s.add(wifi("44:19:b6:00:00:01", "Garage", -60, 1000))) // cached re-read
        assertFalse(s.add(wifi("not a mac", "x", -60, 1000)))
        val src = s.source(SignalStore.idOf(SignalKind.WIFI, "44:19:B6:00:00:01"))!!
        assertEquals("Garage", src.name)
        assertEquals("Hikvision", src.vendor?.name)
        assertNull(s.source("WIFI:00:00:00:00:00:00"))
    }

    @Test fun forgetsSourcesThatGoQuiet() {
        val s = SignalStore(vendors)
        s.add(ble("C0:00:00:00:00:01", "Tag", -60, 0))
        s.add(wifi("00:11:22:33:44:55", "Home", -50, 0))
        val later = s.snapshot(SignalStore.BLE_STALE_MS + 1)
        assertEquals(listOf(SignalKind.WIFI), later.map { it.kind })
    }

    @Test fun bluetoothVendorFromCompanyIdAndRandomAddresses() {
        val s = SignalStore(vendors)
        s.add(ble("44:19:B6:00:00:09", null, -60, 0, public = false, ids = listOf(0x038F)))
        val src = s.snapshot(10).single()
        assertEquals("Xiaomi", src.vendor?.name) // the random address isn't looked up as Hikvision
        assertTrue(src.privateAddress)
    }

    @Test fun ignoresGarbageAddresses() {
        val s = SignalStore(vendors)
        s.add(wifi("??", "x", -50, 0))
        assertTrue(s.snapshot(1).isEmpty())
        assertNull(s.history("WIFI:??").firstOrNull())
    }
}
