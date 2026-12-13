package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Bluetooth devices that switch to a new private address, and look-alikes that shouldn't be joined. */
class AddressChangeTest {
    private val makers = Makers.parse("004C\tApple\n")

    private fun field(type: Int, vararg data: Int) = byteArrayOf((data.size + 1).toByte(), type.toByte()) + data.map { it.toByte() }

    /** AirPods Pro proximity pairing message; [key] stands for the bytes that change with the address. */
    private fun airPodsPro(key: Int) = Advert.parse(
        field(0x01, 0x1A) + field(0xFF, 0x4C, 0x00, 0x07, 0x19, 0x01, 0x0E, 0x20, 0x55, 0x99, 0x07, 0x39, 0x00, 0x00, *IntArray(16) { key })
    )

    private fun airTag(key: Int) = Advert.parse(field(0x01, 0x06) + field(0xFF, 0x4C, 0x00, 0x12, 0x19, 0x10, *IntArray(24) { key }))

    private fun seen(address: String, t: Long, rssi: Int, advert: Advert?, public: Boolean? = null) =
        Observation(SignalKind.BLE, address, null, rssi, t, advert = advert, addressIsPublic = public)

    private val store = SignalStore(VendorDb.EMPTY, makers)

    /** Advertises every 200 ms from [from] until [until] (exclusive). */
    private fun advertise(address: String, from: Long, until: Long, rssi: Int, advert: (Long) -> Advert?, public: Boolean? = null) {
        var t = from
        while (t < until) {
            store.add(seen(address, t, rssi, advert(t), public))
            t += 200
        }
    }

    private fun bleIds(now: Long) = store.snapshot(now).filter { it.kind == SignalKind.BLE }

    @Test
    fun followsAirPodsAcrossAnAddressChange() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) })
        advertise("5B:00:00:00:00:02", 10_000, 16_000, -56, { airPodsPro(2) })

        val list = bleIds(16_000)
        assertEquals(1, list.size)
        val s = list.single()
        assertEquals("BLE:4A:00:00:00:00:01", s.id) // first id kept, so names and the finder stay on it
        assertEquals("5B:00:00:00:00:02", s.address)
        assertEquals(1, s.addressChanges)
        assertEquals("AirPods Pro", s.identity?.label)
        assertEquals("BLE:4A:00:00:00:00:01", store.idFor(seen("5B:00:00:00:00:02", 16_000, -56, null)))
        // History carries on across the change.
        assertEquals(true, store.history(s.id).any { it.timeMs < 10_000 } && store.history(s.id).any { it.timeMs >= 10_000 })
    }

    @Test
    fun followsSeveralChangesInARow() {
        advertise("4A:00:00:00:00:01", 0, 5_000, -60, { airTag(1) })
        advertise("4A:00:00:00:00:02", 5_000, 10_000, -61, { airTag(2) })
        advertise("4A:00:00:00:00:03", 10_000, 15_000, -60, { airTag(3) })

        val s = bleIds(15_000).single()
        assertEquals("BLE:4A:00:00:00:00:01", s.id)
        assertEquals(2, s.addressChanges)
        assertEquals("AirTag", s.identity?.label)
    }

    @Test
    fun twoIdenticalDevicesChangingAtOnceAreNotGuessed() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) })
        advertise("4A:00:00:00:00:02", 0, 10_000, -57, { airPodsPro(2) })
        advertise("4A:00:00:00:00:03", 10_000, 15_000, -56, { airPodsPro(3) })
        advertise("4A:00:00:00:00:04", 10_000, 15_000, -56, { airPodsPro(4) })

        val ids = bleIds(15_000).map { it.id }.toSet()
        assertEquals(setOf("BLE:4A:00:00:00:00:03", "BLE:4A:00:00:00:00:04"), ids.filter { it.endsWith("3") || it.endsWith("4") }.toSet())
        assertEquals(0, bleIds(15_000).sumOf { it.addressChanges })
    }

    @Test
    fun aLookAlikeThatKeepsAdvertisingIsNotTheOne() {
        // Two identical AirPods; only the first changes address, the second carries on.
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) })
        advertise("4A:00:00:00:00:02", 0, 16_000, -58, { airPodsPro(2) })
        advertise("4A:00:00:00:00:03", 10_000, 16_000, -55, { airPodsPro(3) })

        val list = bleIds(16_000)
        val joined = list.single { it.addressChanges == 1 }
        assertEquals("BLE:4A:00:00:00:00:01", joined.id)
        assertEquals("4A:00:00:00:00:03", joined.address)
        assertEquals(2, list.size)
    }

    @Test
    fun aDifferentKindOfDeviceIsNeverJoined() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) })
        advertise("4A:00:00:00:00:02", 10_000, 15_000, -55, { airTag(2) })
        assertEquals(0, bleIds(15_000).sumOf { it.addressChanges })
        assertEquals(2, bleIds(15_000).size)
    }

    @Test
    fun aMuchStrongerOrWeakerNewcomerIsSomethingElse() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) })
        advertise("4A:00:00:00:00:02", 10_000, 15_000, -80, { airPodsPro(2) })
        assertEquals(0, bleIds(15_000).sumOf { it.addressChanges })
    }

    @Test
    fun devicesFadingAtTheEdgeOfRangeAreLeftAlone() {
        // One walks out of range as an identical one walks in: both weak.
        advertise("4A:00:00:00:00:01", 0, 10_000, -92, { airPodsPro(1) })
        advertise("4A:00:00:00:00:02", 10_000, 15_000, -91, { airPodsPro(2) })
        assertEquals(0, bleIds(15_000).sumOf { it.addressChanges })
    }

    @Test
    fun aLongSilenceBreaksTheChain() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) })
        advertise("4A:00:00:00:00:02", 20_000, 25_000, -55, { airPodsPro(2) })
        assertEquals(0, bleIds(25_000).sumOf { it.addressChanges })
    }

    @Test
    fun publicAddressesNeverChangeSoAreNeverJoined() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { airPodsPro(1) }, public = true)
        advertise("4A:00:00:00:00:02", 10_000, 15_000, -55, { airPodsPro(2) }, public = true)
        assertEquals(0, bleIds(15_000).sumOf { it.addressChanges })
    }

    @Test
    fun devicesWithoutAdvertisementCluesAreNotJoined() {
        advertise("4A:00:00:00:00:01", 0, 10_000, -55, { null })
        advertise("4A:00:00:00:00:02", 10_000, 15_000, -55, { null })
        assertEquals(0, bleIds(15_000).sumOf { it.addressChanges })
        assertNull(bleIds(15_000).first().identity)
    }

    @Test
    fun theMostTellingIdentityStaysWhenMessagesAlternate() {
        // An Apple Watch alternates a generic Nearby Info message with its Watch-only one.
        val nearby = Advert.parse(field(0xFF, 0x4C, 0x00, 0x10, 0x05, 0x01, 0x18, 0x1A, 0x2B, 0x3C))
        val watch = Advert.parse(field(0xFF, 0x4C, 0x00, 0x0B, 0x03, 0x00, 0x00, 0x3F))
        advertise("4A:00:00:00:00:01", 0, 4_000, -50, { t -> if ((t / 200) % 2 == 0L) watch else nearby })
        assertEquals("Apple Watch", bleIds(4_000).single().identity?.label)
    }
}
