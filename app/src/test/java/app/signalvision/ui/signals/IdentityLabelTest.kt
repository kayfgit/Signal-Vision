package app.signalvision.ui.signals

import app.signalvision.signals.Assessment
import app.signalvision.signals.DeviceType
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdentityLabelTest {
    private val airPods = Identity("AirPods Pro", DeviceType.EARBUDS, "Apple", "fp", Identity.MODEL)
    private val apple = Identity("Apple device", null, "Apple", "fp2", Identity.MAKER)

    private fun source(identity: Identity?, name: String? = null, custom: String? = null) = SignalSource(
        id = "BLE:4a:00",
        kind = SignalKind.BLE,
        address = "4a:00",
        name = name,
        vendor = null,
        assessment = Assessment.NONE,
        rssi = -60,
        smoothedRssi = -60f,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = true,
        customName = custom,
        identity = identity
    )

    @Test
    fun unnamedDevicesShowWhatTheySayTheyAre() {
        assertEquals("AirPods Pro", source(airPods).label)
        assertEquals("Apple device", source(apple).label)
        assertEquals("Unnamed device", source(null).label)
    }

    @Test
    fun yourNameAndTheirOwnStillComeFirst() {
        assertEquals("Buds", source(airPods, name = "Buds").label)
        assertEquals("Mine", source(airPods, name = "Buds", custom = "Mine").label)
    }

    @Test
    fun rowSaysTheMakerOnlyWhenTheNameDoesNot() {
        assertEquals("Apple", rowDetail(source(airPods)))
        assertNull(rowDetail(source(apple)))
    }

    @Test
    fun renameSheetSaysWhatKindOfDeviceANamedOneIs() {
        assertEquals("Bluetooth · Apple · AirPods Pro · Broadcasts “Buds”", renameDetail(source(airPods, name = "Buds", custom = "Mine")))
        assertEquals("Bluetooth · Apple", renameDetail(source(airPods)))
    }
}
