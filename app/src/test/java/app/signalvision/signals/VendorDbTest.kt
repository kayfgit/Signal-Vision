package app.signalvision.signals

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VendorDbTest {
    private val sample = VendorDb.parse(
        """
        # comment
        oui	4419B6	Hikvision	CAMERA
        oui	70B3D5123	Tiny Camera Co	CAMERA
        oui	70B3D5	Big Generic	MIXED
        bt	0870	Wyze	CAMERA
        bt	zz	Broken	CAMERA
        oui	AABBCC	Unknown category	ROUTER
        """.trimIndent()
    )

    @Test fun findsVendorByPrefix() {
        assertEquals("Hikvision", sample.byMac("44:19:b6:aa:bb:cc")?.name)
        assertNull(sample.byMac("00:11:22:33:44:55"))
    }

    @Test fun longestPrefixWins() {
        assertEquals("Tiny Camera Co", sample.byMac("70:B3:D5:12:34:56")?.name)
        assertEquals("Big Generic", sample.byMac("70:B3:D5:99:34:56")?.name)
    }

    @Test fun madeUpAddressesHaveNoVendor() {
        assertNull(sample.byMac("46:19:B6:AA:BB:CC")) // Hikvision prefix with the local bit set
    }

    @Test fun bluetoothCompanyIdsAndBadLines() {
        assertEquals(Vendor("Wyze", VendorCategory.CAMERA), sample.byCompanyId(0x0870))
        assertEquals(3, sample.prefixCount)
    }

    @Test fun bundledListHasTheMainCameraMakers() {
        val db = VendorDb.parse(File("src/main/assets/vendors.tsv").readText())
        assertTrue(db.prefixCount > 1000)
        assertEquals(Vendor("Hikvision", VendorCategory.CAMERA), db.byMac("44:19:B6:00:00:01"))
        assertEquals(Vendor("Hikvision", VendorCategory.CAMERA), db.byMac("C0:56:E3:00:00:01"))
        assertEquals(VendorCategory.MIXED, db.byCompanyId(0x038F)?.category) // Xiaomi
        assertEquals(VendorCategory.CAMERA, db.byCompanyId(0x0C19)?.category) // Arlo
    }
}
