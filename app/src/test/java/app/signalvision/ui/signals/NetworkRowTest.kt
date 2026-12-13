package app.signalvision.ui.signals

import app.signalvision.signals.Assessment
import app.signalvision.signals.NetworkDetails
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.WpsDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRowTest {
    private val details = NetworkDetails(
        security = "WPA2",
        wps = true,
        wpsDevice = WpsDevice("HG8145V5", "Huawei", "EchoLife", "HG8145V5", 6),
        country = "BR",
        stations = 4,
        channelBusyPercent = 31,
        streams = 2,
        generation = "Wi-Fi 5",
        widthMhz = 80,
        channel = 36,
        hiddenNameLength = 7,
        vendorTags = listOf("Broadcom"),
        rttResponder = false,
        passpoint = false
    )

    private fun wifi(name: String?, network: NetworkDetails? = details, router: String? = null, maker: String? = null) = SignalSource(
        id = "WIFI:ac:84",
        kind = SignalKind.WIFI,
        address = "ac:84:c6:12:34:52",
        name = name,
        vendor = null,
        assessment = Assessment.NONE,
        rssi = -60,
        smoothedRssi = -60f,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = 5180,
        txPower = null,
        privateAddress = false,
        maker = maker,
        network = network,
        sameRouterAs = router
    )

    @Test
    fun aHiddenNetworkSaysWhichRouterItSharesFirst() {
        assertEquals("Same router as FAMILIA BARROS · 5 GHz", rowDetail(wifi(null, router = "FAMILIA BARROS")))
    }

    @Test
    fun otherwiseItsModelThenItsMaker() {
        assertEquals("Huawei EchoLife HG8145V5 · 5 GHz", rowDetail(wifi("Home")))
        assertEquals("TP-Link · 5 GHz", rowDetail(wifi("Home", network = null, maker = "TP-Link")))
        assertEquals("5 GHz", rowDetail(wifi("Home", network = null)))
    }

    @Test
    fun detailsListEverythingKnown() {
        val rows = detailRows(wifi(null, router = "FAMILIA BARROS", maker = "Huawei")).toMap()
        assertEquals("7 characters long", rows["Hidden name"])
        assertEquals("WPA2", rows["Security"])
        assertEquals("On", rows["WPS push-button"])
        assertEquals("Huawei EchoLife HG8145V5", rows["Device"])
        assertEquals("Router or access point", rows["Device type"])
        assertEquals("5 GHz · channel 36 · 80 MHz wide", rows["Channel"])
        assertEquals("4", rows["Devices connected"])
        assertEquals("31%", rows["Channel busy"])
        assertEquals("FAMILIA BARROS", rows["Same router as"])
        assertEquals("Broadcom", rows["Chips / software"])
        assertTrue(detailRows(wifi(null, network = null)).toMap()["Hidden name"] == "Not broadcast")
    }
}
