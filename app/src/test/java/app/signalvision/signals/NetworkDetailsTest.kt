package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Elements follow IEEE 802.11 and the WPS attribute encoding in hostap (src/wps). */
class NetworkDetailsTest {
    private val makers = MacMakers.parse("# test\nBroadcom\nApple\nTP-Link\n--\n001018\t0\n0017F2\t1\nF4F26D\t2\n")

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** One WPS attribute: 2-byte big-endian type and length, then the value. */
    private fun wpsAttr(type: Int, value: ByteArray) = bytes(type shr 8, type and 0xFF, value.size shr 8, value.size and 0xFF) + value

    private fun wpsElement(vararg attrs: ByteArray) =
        WifiElement(221, 0, bytes(0x00, 0x50, 0xF2, 0x04) + attrs.fold(ByteArray(0)) { a, b -> a + b })

    private fun parse(caps: String = "[RSN-PSK-CCMP][ESS]", mhz: Int = 2437, gen: Int? = null, vararg elements: WifiElement) =
        NetworkDetails.parse(WifiRaw(caps, 20, gen, elements = elements.toList()), mhz, makers)!!

    @Test
    fun readsSecurityFromAndroidsCapabilityString() {
        assertEquals("WPA2", NetworkDetails.security("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]"))
        assertEquals("WPA3", NetworkDetails.security("[RSN-SAE-CCMP][ESS]"))
        assertEquals("WPA2/WPA3", NetworkDetails.security("[RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals("WPA/WPA2", NetworkDetails.security("[WPA-PSK-CCMP+TKIP][RSN-PSK-CCMP+TKIP][ESS]"))
        assertEquals("WPA2-Enterprise", NetworkDetails.security("[RSN-EAP/SHA1-CCMP][ESS]"))
        assertEquals("WEP (easily cracked)", NetworkDetails.security("[WEP][ESS]"))
        assertEquals("Open (no password)", NetworkDetails.security("[ESS]"))
        assertEquals("Enhanced Open (encrypted, no password)", NetworkDetails.security("[RSN-OWE-CCMP][ESS]"))
        assertNull(NetworkDetails.security(""))
    }

    @Test
    fun readsTheRoutersWpsDeviceInfo() {
        val d = parse(
            "[RSN-PSK-CCMP][ESS][WPS]",
            2437,
            null,
            wpsElement(
                wpsAttr(0x1044, bytes(0x02)),
                wpsAttr(0x1021, "Huawei Technologies Co., Ltd.".toByteArray()),
                wpsAttr(0x1023, "EchoLife".toByteArray()),
                wpsAttr(0x1024, "HG8145V5".toByteArray()),
                wpsAttr(0x1011, "HG8145V5".toByteArray()),
                wpsAttr(0x1054, bytes(0x00, 0x06, 0x00, 0x50, 0xF2, 0x04, 0x00, 0x01))
            )
        )
        assertTrue(d.wps)
        val w = d.wpsDevice!!
        assertEquals("Huawei Technologies Co., Ltd.", w.manufacturer)
        assertEquals("Router or access point", w.categoryName)
        assertEquals("Huawei Technologies Co., Ltd. EchoLife HG8145V5", w.model)
    }

    @Test
    fun wpsFillerValuesAreDropped() {
        val w = NetworkDetails.parseWps(
            wpsAttr(0x1023, "123456".toByteArray()) + wpsAttr(0x1024, "0000".toByteArray()) + wpsAttr(0x1011, "Cam".toByteArray())
        )!!
        assertNull(w.modelName)
        assertNull(w.modelNumber)
        assertEquals("Cam", w.model)
    }

    @Test
    fun brokenWpsDataStopsCleanly() {
        assertNull(NetworkDetails.parseWps(bytes(0x10, 0x21, 0x00, 0x40, 0x41)))
    }

    @Test
    fun readsLoadCountryAndStreams() {
        val d = parse(
            "[RSN-PSK-CCMP][ESS]",
            5180,
            5,
            WifiElement(7, 0, "BR ".toByteArray() + bytes(1, 13, 20)),
            // 12 devices connected, channel 128/255 busy.
            WifiElement(11, 0, bytes(12, 0, 128, 0, 0)),
            // HT: two streams' worth of MCS bits.
            WifiElement(45, 0, bytes(0xEF, 0x01, 0x17, 0xFF, 0xFF, 0x00, 0x00) + ByteArray(19)),
            // VHT: streams 1-3 supported (00), the rest not (11): map 0xFFEA.
            WifiElement(191, 0, bytes(0, 0, 0, 0, 0xEA, 0xFF, 0, 0, 0, 0, 0, 0))
        )
        assertEquals("BR", d.country)
        assertEquals(12, d.stations)
        assertEquals(50, d.channelBusyPercent)
        assertEquals(3, d.streams)
        assertEquals("Wi-Fi 5", d.generation)
        assertEquals(36, d.channel)
    }

    @Test
    fun aHiddenNetworkThatKeepsItsNameLength() {
        val d = parse("[RSN-PSK-CCMP][ESS]", 2412, null, WifiElement(0, 0, ByteArray(9)))
        assertEquals(9, d.hiddenNameLength)
        assertNull(parse("[ESS]", 2412, null, WifiElement(0, 0, ByteArray(0))).hiddenNameLength)
    }

    @Test
    fun vendorElementsNameChipMakersButNotStandardsBodies() {
        val d = parse(
            "[ESS]",
            2412,
            null,
            WifiElement(221, 0, bytes(0x00, 0x10, 0x18, 0x02, 0x00)),
            WifiElement(221, 0, bytes(0x00, 0x50, 0xF2, 0x02, 0x01)), // WMM
            WifiElement(221, 0, bytes(0x00, 0x17, 0xF2, 0x06))
        )
        assertEquals(listOf("Broadcom", "Apple"), d.vendorTags)
        assertFalse(d.wps)
    }

    @Test
    fun generationAndChannels() {
        assertEquals("Wi-Fi 6E", parse(mhz = 6115, gen = 6).generation)
        assertEquals("Wi-Fi 6", parse(mhz = 5500, gen = 6).generation)
        assertEquals(14, NetworkDetails.channel(2484))
        assertEquals(1, NetworkDetails.channel(2412))
        assertEquals(33, NetworkDetails.channel(6115))
    }

    @Test
    fun macMakersLookUpTheLongestPrefix() {
        val m = MacMakers.parse("Big\nSmall\n--\nF4F26D\t0\nF4F26D5\t1\n")
        assertEquals("Small", m.name("F4:F2:6D:50:00:01"))
        assertEquals("Big", m.name("F4:F2:6D:A0:00:01"))
        assertNull(m.name("F6:F2:6D:A0:00:01")) // made-up address
        assertNull(m.name("00:11:22:33:44:55"))
    }
}
