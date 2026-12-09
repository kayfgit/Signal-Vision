package app.signalvision.log

import app.signalvision.signals.Observation
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalStore
import app.signalvision.signals.VendorDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleRecorderTest {
    private val store = SignalStore(VendorDb.parse("oui\t4419B6\tHikvision\tCAMERA"))
    private val fix = SampleGate.Fix(-23.55, -46.63, 5f, 10_000)

    private fun seen(mac: String, rssi: Int, t: Long, name: String? = null): Pair<Observation, String> {
        val o = Observation(SignalKind.WIFI, mac, name, rssi, t)
        store.add(o)
        return o to SignalStore.idOf(SignalKind.WIFI, mac.uppercase())
    }

    @Test fun logsFreshReadingsWithThePositionAndClockTime() {
        val r = SampleRecorder()
        val (o, id) = seen("44:19:b6:00:00:01", -61, 9_000, "IPC-Garage")
        assertTrue(r.offer(o, store.source(id), fix, nowMs = 10_000, wallMs = 1_700_000_010_000))
        val b = r.drain()
        val sample = b.samples.single()
        assertEquals(-61, sample.rssi)
        assertEquals(-23.55, sample.lat, 0.0)
        assertEquals(1_700_000_009_000, sample.time) // when it was heard, not when it was logged
        val src = b.sources.single()
        assertEquals("Hikvision", src.vendor)
        assertEquals(2, src.suspicion) // likely camera
        assertTrue(r.drain().isEmpty)
        assertEquals(1, r.total)
        assertEquals(1, r.signals)
    }

    @Test fun skipsOldCachedReadingsAndUnknownSources() {
        val r = SampleRecorder()
        val (old, id) = seen("00:11:22:33:44:55", -70, 1_000)
        assertFalse(r.offer(old, store.source(id), fix, nowMs = 10_000, wallMs = 0))
        val (o, _) = seen("00:11:22:33:44:66", -70, 9_900)
        assertFalse(r.offer(o, null, fix, nowMs = 10_000, wallMs = 0))
    }

    @Test fun mergingKeepsWhatWasKnown() {
        val old = LoggedSource("WIFI:A", "WIFI", "A", "Cam-1", "Hikvision", 2, 100, 200)
        val new = LoggedSource("WIFI:A", "WIFI", "A", null, null, 0, 300, 400)
        val m = LoggedSource.merge(old, new)
        assertEquals("Cam-1", m.name)
        assertEquals("Hikvision", m.vendor)
        assertEquals(2, m.suspicion)
        assertEquals(100, m.firstSeenMs)
        assertEquals(400, m.lastSeenMs)
    }
}
