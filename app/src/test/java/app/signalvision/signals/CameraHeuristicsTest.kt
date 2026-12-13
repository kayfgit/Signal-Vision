package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraHeuristicsTest {
    private val hikvision = Vendor("Hikvision", VendorCategory.CAMERA)
    private val tpLink = Vendor("TP-Link (Tapo)", VendorCategory.MIXED)

    private fun level(name: String?, vendor: Vendor? = null) = CameraHeuristics.assess(name, vendor).level

    @Test fun cameraMakerAloneIsLikely() {
        val a = CameraHeuristics.assess("Casa 2.4G", hikvision)
        assertEquals(Suspicion.LIKELY, a.level)
        assertTrue(a.reasons.single().contains("Hikvision"))
    }

    @Test fun defaultCameraNetworkNamesAreLikely() {
        listOf(
            "HIK-DS2CD1234", "EZVIZ_C6N_123456", "Tapo_Cam_1A2B", "TAPO_C200_ABCD", "Reolink-E1", "IPC365-123456",
            "IPCAM-8812", "MV12345678", "GW_AP_0123456", "CloudCam_ABC", "Imou_C22", "Wyze Cam v3", "CAM-1A2B", "DVR-0042"
        ).forEach { assertEquals(it, Suspicion.LIKELY, level(it)) }
    }

    @Test fun mentioningACameraIsOnlyPossible() {
        listOf("Câmera Sala", "Baby Cam", "Campainha", "SmartLife-1A2B").forEach {
            assertEquals(it, Suspicion.POSSIBLE, level(it))
        }
    }

    @Test fun mixedMakerPlusCameraNameIsLikely() {
        val a = CameraHeuristics.assess("Camera Garagem", tpLink)
        assertEquals(Suspicion.LIKELY, a.level)
        assertEquals(2, a.reasons.size)
    }

    @Test fun ordinaryRoutersAndDevicesAreNotFlagged() {
        listOf("TP-Link_5G_ABCD", "NET_2G1A2B3C", "VIVOFIBRA-1234", "Galaxy S24", "Camila iPhone", "Cambridge Guest", "Hikari", null, "")
            .forEach { assertEquals(it.toString(), Suspicion.NONE, level(it, tpLink.takeIf { _ -> it?.startsWith("TP") == true })) }
    }

    @Test fun reasonUsesTheRightArticle() {
        assertEquals("Name looks like an IP camera", CameraHeuristics.assess("IPC365-7F2A", null).reasons.single())
        assertEquals("Name looks like an EZVIZ", CameraHeuristics.assess("EZVIZ_C6N", null).reasons.single())
        assertEquals("Name looks like a Hikvision", CameraHeuristics.assess("HIK-1234", null).reasons.single())
    }
}
