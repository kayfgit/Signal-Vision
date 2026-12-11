package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SameRouterTest {
    @Test
    fun neighbouringAddressesAreTheSameRouter() {
        assertEquals(1, SignalStore.routerDistance("AC:84:C6:12:34:50", "AC:84:C6:12:34:51"))
        // Extra network with the "made-up" bit set on the first byte.
        assertEquals(1, SignalStore.routerDistance("AE:84:C6:12:34:50", "AC:84:C6:12:34:50"))
    }

    @Test
    fun unrelatedAddressesAreNot() {
        assertNull(SignalStore.routerDistance("AC:84:C6:12:34:50", "AC:84:C6:12:35:50"))
        assertNull(SignalStore.routerDistance("AC:84:C6:12:34:00", "AC:84:C6:12:34:80"))
        assertNull(SignalStore.routerDistance("AC:84:C6:12:34:50", "AC:84:C6:12:34:50"))
        assertNull(SignalStore.routerDistance("10:84:C6:12:34:50", "20:84:C6:12:34:50"))
    }

    private fun wifi(address: String, name: String?, caps: String = "[RSN-PSK-CCMP][ESS]", vararg el: WifiElement) =
        Observation(SignalKind.WIFI, address, name, -50, 1_000, 2437, wifi = WifiRaw(caps, elements = el.toList()))

    @Test
    fun aHiddenNetworkShowsWhichNamedOneShareItsRouter() {
        val store = SignalStore(VendorDb.EMPTY)
        store.add(wifi("AC:84:C6:12:34:50", "FAMILIA BARROS_2.4G"))
        store.add(wifi("AC:84:C6:12:34:52", null))
        store.add(wifi("10:20:30:40:50:60", null))
        val list = store.snapshot(2_000)
        assertEquals("FAMILIA BARROS_2.4G", list.single { it.address == "AC:84:C6:12:34:52" }.sameRouterAs)
        assertNull(list.single { it.address == "10:20:30:40:50:60" }.sameRouterAs)
        assertNull(list.single { it.address == "AC:84:C6:12:34:50" }.sameRouterAs)
    }

    @Test
    fun aNetworkThatSaysItIsACameraIsFlagged() {
        val store = SignalStore(VendorDb.EMPTY)
        val wps =
            byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x04, 0x10, 0x54, 0x00, 0x08, 0x00, 0x04, 0x00, 0x50, 0xF2.toByte(), 0x04, 0x00, 0x01)
        store.add(wifi("10:20:30:40:50:60", "MyNet", "[RSN-PSK-CCMP][ESS][WPS]", WifiElement(221, 0, wps)))
        val s = store.snapshot(2_000).single()
        assertEquals(Suspicion.LIKELY, s.assessment.level)
        assertEquals("Camera", s.network?.wpsDevice?.categoryName)
    }

    @Test
    fun detailsSurviveTheConnectedNetworkPoll() {
        val store = SignalStore(VendorDb.EMPTY)
        store.add(wifi("10:20:30:40:50:60", "Home", "[RSN-SAE-CCMP][ESS]"))
        store.add(Observation(SignalKind.WIFI, "10:20:30:40:50:60", "Home", -48, 2_000, 2437))
        assertEquals("WPA3", store.snapshot(2_500).single().network?.security)
    }
}
