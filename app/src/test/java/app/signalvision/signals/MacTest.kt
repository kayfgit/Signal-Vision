package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacTest {
    @Test fun normalizesCommonFormats() {
        assertEquals("44:19:B6:01:02:03", Mac.normalize("44:19:b6:01:02:03"))
        assertEquals("44:19:B6:01:02:03", Mac.normalize("44-19-B6-01-02-03"))
        assertEquals("44:19:B6:01:02:03", Mac.normalize("4419.b601.0203"))
        assertNull(Mac.normalize("not a mac"))
        assertNull(Mac.normalize("44:19:B6:01:02"))
    }

    @Test fun spotsMadeUpAddresses() {
        assertFalse(Mac.isLocallyAdministered("44:19:B6:01:02:03")) // Hikvision, factory address
        assertTrue(Mac.isLocallyAdministered("DA:A1:19:00:11:22")) // randomised phone MAC (x2, x6, xA, xE)
        assertTrue(Mac.isLocallyAdministered("02:00:00:00:00:00"))
    }
}
