package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SignalNamesTest {
    private fun source(id: String, kind: SignalKind = SignalKind.BLE, name: String? = null) = SignalSource(
        id = id,
        kind = kind,
        address = id.substringAfter(':'),
        name = name,
        vendor = null,
        assessment = Assessment.NONE,
        rssi = -60,
        smoothedRssi = -60f,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = false
    )

    @Test
    fun trimsAndCollapsesWhitespace() {
        assertEquals("my watch mini x", SignalNames.normalize("  my   watch\tmini\nx  "))
    }

    @Test
    fun blankMeansRemove() {
        assertNull(SignalNames.normalize(""))
        assertNull(SignalNames.normalize("   \n\t "))
    }

    @Test
    fun dropsControlCharacters() {
        assertEquals("ab", SignalNames.normalize("a\u0000b\u0007"))
    }

    @Test
    fun capsLength() {
        val long = "x".repeat(100)
        assertEquals(SignalNames.MAX_LENGTH, SignalNames.normalize(long)!!.length)
    }

    @Test
    fun neverSplitsAnEmoji() {
        // 39 letters, then a watch emoji (two chars) straddling the cap.
        val input = "a".repeat(SignalNames.MAX_LENGTH - 1) + "⌚🕒"
        val out = SignalNames.normalize(input)!!
        assertEquals(SignalNames.MAX_LENGTH, out.length)
        assertEquals('⌚', out.last())
        val cut = SignalNames.normalize("a".repeat(SignalNames.MAX_LENGTH - 1) + "🕒")!!
        assertEquals("a".repeat(SignalNames.MAX_LENGTH - 1), cut)
    }

    @Test
    fun applyPutsNamesOnMatchingIdsOnly() {
        val list = listOf(source("BLE:01"), source("BLE:02", name = "Buds"))
        val named = SignalNames.apply(list, mapOf("BLE:02" to "My buds", "BLE:99" to "Gone"))
        assertNull(named[0].customName)
        assertEquals("My buds", named[1].customName)
        assertEquals("Buds", named[1].name)
    }

    @Test
    fun applyWithNoNamesKeepsTheSameList() {
        val list = listOf(source("BLE:01"))
        assertSame(list, SignalNames.apply(list, emptyMap()))
    }

    @Test
    fun labelPrefersYourNameThenItsOwnThenTheKind() {
        assertEquals("Unnamed device", source("BLE:01").label)
        assertEquals("Hidden network", source("WIFI:01", SignalKind.WIFI).label)
        assertEquals("Buds", source("BLE:02", name = "Buds").label)
        assertEquals("My buds", source("BLE:02", name = "Buds").copy(customName = "My buds").label)
    }
}
