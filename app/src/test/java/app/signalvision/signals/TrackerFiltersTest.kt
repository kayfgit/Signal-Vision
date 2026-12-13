package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tracker Guard's scan filters let through every tracker the app recognises, and little else. */
class TrackerFiltersTest {

    private fun findMy(status: Int) =
        Advert(manufacturerData = mapOf(DeviceIdentifier.APPLE to byteArrayOf(0x12, 0x19, status.toByte()) + ByteArray(24)))

    private val trackers = mapOf(
        "AirTag" to findMy(0x10),
        "Find My tracker" to findMy(0x08),
        "Samsung SmartTag" to Advert(serviceData = mapOf(0xFD5A to byteArrayOf(0x10, 0x01))),
        "Tile tracker" to Advert(serviceUuids = listOf(0xFEED)),
        "Chipolo tracker" to Advert(serviceData = mapOf(0xFE33 to byteArrayOf(0x01))),
        "Pebblebee tracker" to Advert(serviceUuids = listOf(0xFA25)),
        "Find Hub tracker" to Advert(flags = 0x06, serviceData = mapOf(0xFEAA to byteArrayOf(0x41, 0x00)))
    )

    @Test
    fun everyTrackerKindPassesTheFilters() {
        trackers.forEach { (label, advert) ->
            val identity = DeviceIdentifier.identify(advert, Makers.EMPTY)
            assertEquals(label, identity?.label)
            assertEquals(label, DeviceType.TRACKER, identity?.type)
            assertTrue(label, TrackerFilters.matches(advert))
        }
    }

    @Test
    fun earbudsBeaconsAndRoutersDoNotWakeTheScan() {
        val airPods = Advert(manufacturerData = mapOf(DeviceIdentifier.APPLE to byteArrayOf(0x07, 0x19, 0x01, 0x0E, 0x20) + ByteArray(22)))
        val eddystoneUrl = Advert(serviceData = mapOf(0xFEAA to byteArrayOf(0x10, 0x00)))
        val fastPair = Advert(serviceData = mapOf(0xFE2C to byteArrayOf(0x00)))
        listOf(airPods, eddystoneUrl, fastPair, Advert()).forEach { assertFalse(TrackerFilters.matches(it)) }
    }

    @Test
    fun uuidsUseTheBluetoothBase() {
        assertEquals("0000feed-0000-1000-8000-00805f9b34fb", TrackerFilters.uuidString(0xFEED))
    }
}
