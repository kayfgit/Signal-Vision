package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Packets follow the layouts in furiousMAC/continuity (Apple), AirGuard (trackers) and the Bluetooth Core Supplement. */
class DeviceIdentifierTest {
    private val makers = Makers.parse("# test\n004C\tApple\n0075\tSamsung\n0087\tGarmin\n0006\tMicrosoft\n")

    /** One advertisement field: length, type, data. */
    private fun field(type: Int, vararg data: Int) = byteArrayOf((data.size + 1).toByte(), type.toByte()) + data.map { it.toByte() }

    private fun adv(vararg fields: ByteArray) = fields.fold(ByteArray(0)) { acc, f -> acc + f }

    private fun apple(vararg payload: Int) = field(0xFF, 0x4C, 0x00, *payload)

    private fun repeat(n: Int, v: Int) = IntArray(n) { v }

    private fun identify(bytes: ByteArray) = DeviceIdentifier.identify(Advert.parse(bytes), makers)

    // furiousMAC's example: prefix 01, model 0E20 (AirPods Pro), status 55, battery 99, case 07, lid 57, colour 00, 00, 16 encrypted bytes.
    private fun airPodsPro(status: Int = 0x55, battery: Int = 0x99, key: Int = 0x96) =
        adv(field(0x01, 0x1A), apple(0x07, 0x19, 0x01, 0x0E, 0x20, status, battery, 0x07, 0x39, 0x00, 0x00, *repeat(16, key)))

    // Find My, full form: status (0x10 = AirTag, AirGuard's filter), 22 key bytes, key bits, hint.
    private fun findMy(status: Int, key: Int = 0x11) = adv(field(0x01, 0x06), apple(0x12, 0x19, status, *repeat(22, key), 0x01, 0x00))

    @Test
    fun parsesTheCommonFields() {
        val a = Advert.parse(
            adv(
                field(0x01, 0x06),
                field(0x09, 'W'.code, 'a'.code, 't'.code),
                field(0x0A, 0xF4),
                field(0x19, 0xC0, 0x00),
                field(0x03, 0x0F, 0x18)
            )
        )!!
        assertEquals(0x06, a.flags)
        assertEquals("Wat", a.name)
        assertEquals(-12, a.txPower)
        assertEquals(0x00C0, a.appearance)
        assertEquals(listOf(0x180F), a.serviceUuids)
    }

    @Test
    fun stopsAtABrokenFieldInsteadOfCrashing() {
        val a = Advert.parse(adv(field(0x01, 0x06), byteArrayOf(0x09, 0xFF.toByte(), 0x4C)))!!
        assertEquals(0x06, a.flags)
        assertEquals(emptyMap<Int, ByteArray>(), a.manufacturerData)
        assertNull(Advert.parse(ByteArray(0)))
    }

    @Test
    fun airPodsProFromTheirProximityPairingMessage() {
        val id = identify(airPodsPro())!!
        assertEquals("AirPods Pro", id.label)
        assertEquals(DeviceType.EARBUDS, id.type)
        assertEquals("Apple", id.maker)
    }

    @Test
    fun otherAudioModelsAndUnknownOnes() {
        fun model(hi: Int, lo: Int) = identify(adv(apple(0x07, 0x19, 0x01, hi, lo, *repeat(22, 0))))!!.label
        assertEquals("AirPods (2nd gen)", model(0x0F, 0x20))
        assertEquals("AirPods Max", model(0x0A, 0x20))
        assertEquals("Powerbeats Pro", model(0x0B, 0x20))
        assertEquals("AirPods or Beats", model(0x77, 0x20))
    }

    @Test
    fun findMyStatusByteTellsAirTagsFromAirPodsAndOtherTrackers() {
        assertEquals("AirTag", identify(findMy(0x10))!!.label)
        assertEquals(DeviceType.TRACKER, identify(findMy(0x10))!!.type)
        // Battery bits (top two) don't matter.
        assertEquals("AirTag", identify(findMy(0xD0))!!.label)
        assertEquals("AirPods", identify(findMy(0x18))!!.label)
        assertEquals("Find My tracker", identify(findMy(0x08))!!.label)
        assertEquals("Apple device", identify(findMy(0x00))!!.label)
    }

    @Test
    fun appleWatchAndGenericAppleDevices() {
        assertEquals("Apple Watch", identify(adv(apple(0x0B, 0x03, 0x00, 0x00, 0x3F)))!!.label)
        // Nearby Info alone (iPhone, iPad, Mac or Watch) can't say which.
        assertEquals("Apple device", identify(adv(apple(0x10, 0x05, 0x01, 0x18, 0x1A, 0x2B, 0x3C)))!!.label)
        // Several messages: the telling one wins.
        assertEquals("Apple Watch", identify(adv(apple(0x10, 0x05, 0x01, 0x18, 0x1A, 0x2B, 0x3C, 0x0B, 0x03, 0x00, 0x00, 0x3F)))!!.label)
    }

    @Test
    fun trackersByServiceUuid() {
        assertEquals("Samsung SmartTag", identify(adv(field(0x16, 0x5A, 0xFD, 0x10, *repeat(12, 0))))!!.label)
        assertEquals("Tile tracker", identify(adv(field(0x16, 0xED, 0xFE, 0x02, 0x00)))!!.label)
        assertEquals("Chipolo tracker", identify(adv(field(0x03, 0x33, 0xFE)))!!.label)
        assertEquals("Find Hub tracker", identify(adv(field(0x01, 0x06), field(0x16, 0xAA, 0xFE, 0x40, *repeat(20, 1))))!!.label)
        assertEquals("Android phone", identify(adv(field(0x01, 0x02), field(0x16, 0xAA, 0xFE, 0x40, *repeat(20, 1))))!!.label)
        assertEquals("Eddystone beacon", identify(adv(field(0x16, 0xAA, 0xFE, 0x10, 0x00)))!!.label)
    }

    @Test
    fun appearanceAndMaker() {
        val garminWatch = identify(adv(field(0x19, 0xC1, 0x00), field(0xFF, 0x87, 0x00, 0x01, 0x02)))!!
        assertEquals("Garmin watch", garminWatch.label)
        assertEquals(DeviceType.WATCH, garminWatch.type)
        assertEquals("Earbuds", identify(adv(field(0x19, 0x41, 0x09)))!!.label)
        assertEquals("Samsung device", identify(adv(field(0xFF, 0x75, 0x00, 0x42, 0x09)))!!.label)
        assertNull(identify(adv(field(0x01, 0x06))))
    }

    @Test
    fun fingerprintIgnoresWhatChangesWithTheAddress() {
        // Rotating keys, battery and in-ear status change; the model doesn't.
        assertEquals(
            DeviceIdentifier.fingerprint(Advert.parse(airPodsPro())!!),
            DeviceIdentifier.fingerprint(Advert.parse(airPodsPro(status = 0x22, battery = 0x88, key = 0x13))!!)
        )
        assertEquals(
            DeviceIdentifier.fingerprint(Advert.parse(findMy(0x10, 1))!!),
            DeviceIdentifier.fingerprint(Advert.parse(findMy(0x50, 9))!!)
        )
    }

    @Test
    fun fingerprintSeparatesDifferentKindsOfDevice() {
        val pro = DeviceIdentifier.fingerprint(Advert.parse(airPodsPro())!!)
        val max = DeviceIdentifier.fingerprint(Advert.parse(adv(field(0x01, 0x1A), apple(0x07, 0x19, 0x01, 0x0A, 0x20, *repeat(22, 0))))!!)
        assertNotEquals(pro, max)
        assertNotEquals(
            DeviceIdentifier.fingerprint(Advert.parse(findMy(0x10))!!),
            DeviceIdentifier.fingerprint(Advert.parse(findMy(0x18))!!)
        )
    }

    @Test
    fun makersTableParses() {
        assertEquals("Apple", makers.name(0x004C))
        assertNull(makers.name(0x1234))
    }
}
