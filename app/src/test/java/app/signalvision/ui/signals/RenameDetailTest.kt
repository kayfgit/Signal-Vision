package app.signalvision.ui.signals

import app.signalvision.signals.Assessment
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import org.junit.Assert.assertEquals
import org.junit.Test

class RenameDetailTest {
    private fun source(name: String?, custom: String? = null, private: Boolean = false) = SignalSource(
        id = "BLE:aa:bb",
        kind = SignalKind.BLE,
        address = "aa:bb",
        name = name,
        vendor = null,
        assessment = Assessment.NONE,
        rssi = -60,
        smoothedRssi = -60f,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = private,
        customName = custom
    )

    @Test
    fun showsTheAddressSoYouCanTellDevicesApart() {
        assertEquals("Bluetooth · aa:bb", renameDetail(source(null)))
    }

    @Test
    fun hidesAPrivateAddressBecauseItChanges() {
        assertEquals("Bluetooth", renameDetail(source(null, private = true)))
    }

    @Test
    fun renamedStillSaysWhatItBroadcasts() {
        assertEquals("Bluetooth · Broadcasts “Watch” · aa:bb", renameDetail(source("Watch", custom = "Mine")))
        assertEquals("Bluetooth · aa:bb", renameDetail(source("Watch")))
    }
}
