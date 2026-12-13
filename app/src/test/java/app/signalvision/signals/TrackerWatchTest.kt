package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trackers that travel with you versus ones you only walk past. */
class TrackerWatchTest {
    private val min = 60_000L

    /** [m] metres north of a fixed start (0.001° of latitude is about 111 m). */
    private fun north(m: Double) = 52.0 + m / 111_195.0

    private fun TrackerWatch.at(m: Double, minutes: Long, id: String = "BLE:t") =
        offer(id, "AirTag", north(m), 13.0, minutes * min, 1_700_000_000_000L + minutes * min)

    @Test
    fun aTagThatWalksWithYouRaisesOneAlert() {
        val w = TrackerWatch()
        assertNull(w.at(0.0, 0))
        assertNull(w.at(400.0, 5))
        val alert = w.at(800.0, 12)
        assertNotNull(alert)
        assertEquals("BLE:t", alert!!.id)
        assertEquals("AirTag", alert.label)
        assertEquals(3, alert.places)
        assertEquals(800.0, alert.spanMeters, 5.0)
        assertEquals(12, alert.minutes)
        assertEquals(1_700_000_000_000L, alert.firstSeenWallMs)
        // Raised once; it stays listed while it's still around.
        assertNull(w.at(1_200.0, 15))
        assertEquals(4, w.alerts(15 * min).single().places)
    }

    @Test
    fun aTagThatStaysPutNeverAlerts() {
        // Heard all afternoon from around one spot (a neighbour's keys, a tag in a parked car).
        val w = TrackerWatch()
        for (i in 0..120L) assertNull(w.at((i % 7) * 15.0, i))
        assertTrue(w.alerts(120 * min).isEmpty())
    }

    @Test
    fun waitsUntilItHasBeenAroundForAWhile() {
        val w = TrackerWatch()
        assertNull(w.at(0.0, 0))
        assertNull(w.at(500.0, 2))
        assertNull(w.at(1_000.0, 4))
        assertNull(w.at(1_000.0, 9))
        assertNotNull(w.at(1_050.0, 10))
    }

    @Test
    fun yourOwnTagsAreIgnored() {
        val w = TrackerWatch()
        w.ignore("BLE:t")
        listOf(0.0 to 0L, 400.0 to 5L, 800.0 to 12L).forEach { (m, t) -> assertNull(w.at(m, t)) }
        assertTrue(w.alerts(12 * min).isEmpty())

        val other = TrackerWatch()
        listOf(0.0 to 0L, 400.0 to 5L, 800.0 to 12L).forEach { (m, t) -> other.at(m, t) }
        assertEquals(1, other.alerts(12 * min).size)
        other.ignoreAll(listOf("BLE:t"))
        assertTrue("ignoring it later hides it", other.alerts(12 * min).isEmpty())
    }

    @Test
    fun sightingsHoursApartDontAddUp() {
        // Walking past the same tag on the way to work and on the way home isn't being followed.
        val w = TrackerWatch()
        assertNull(w.at(0.0, 0))
        assertNull(w.at(400.0, 5))
        assertNull(w.at(800.0, 5 + 5 * 60))
        assertTrue(w.alerts(5 + 5 * 60 * min).isEmpty())
    }

    @Test
    fun anAlertGoesAwayOnceTheTagIsGone() {
        val w = TrackerWatch()
        listOf(0.0 to 0L, 400.0 to 5L, 800.0 to 12L).forEach { (m, t) -> w.at(m, t) }
        assertEquals(1, w.alerts(60 * min).size)
        assertTrue(w.alerts((12 + 4 * 60 + 1) * min).isEmpty())
    }

    @Test
    fun trackersAreKeptApart() {
        val w = TrackerWatch()
        w.at(0.0, 0, "BLE:a")
        w.at(400.0, 5, "BLE:b")
        w.at(800.0, 12, "BLE:a")
        assertTrue("each tag was only heard in one or two places", w.alerts(12 * min).isEmpty())
    }

    @Test
    fun summaryReadsNaturally() {
        assertEquals(
            "at 4 places over 23 min, up to 1.2 km apart",
            TrackerAlert("x", "AirTag", 4, 1_234.0, 23 * min + 5_000, 0).summary
        )
        assertEquals("at 3 places over 10 min, up to 640 m apart", TrackerAlert("x", "Tile tracker", 3, 648.0, 10 * min, 0).summary)
    }

    @Test
    fun checksMinutesApartAddUpAcrossRestarts() {
        // Tracker Guard: each check may run in a fresh process, so the watch is saved and read back in between.
        val json = kotlinx.serialization.json.Json
        var saved = ""
        fun check(m: Double, minutes: Long): TrackerAlert? {
            val w = TrackerWatch()
            if (saved.isNotEmpty()) w.restore(json.decodeFromString<TrackerWatch.Saved>(saved), minutes * min)
            return w.at(m, minutes).also { saved = json.encodeToString(w.save(minutes * min)) }
        }
        assertNull(check(0.0, 0))
        assertNull(check(600.0, 15))
        val alert = check(1_500.0, 30)
        assertNotNull(alert)
        assertEquals(3, alert!!.places)
        assertEquals(30, alert.minutes)
    }

    @Test
    fun restoringForgetsWhatIsTooOldAndKeepsAlerts() {
        val w = TrackerWatch()
        w.at(0.0, 0, id = "BLE:old")
        w.at(0.0, 0)
        w.at(400.0, 5)
        w.at(800.0, 12)
        val saved = w.save(12 * min)
        val later = TrackerWatch()
        later.restore(saved, 12 * min + TrackerWatch.FORGET_MS - 1)
        // The alert survives (raised once: no new alert for the same tag), the other tag is still remembered...
        assertEquals(listOf("BLE:t"), later.alerts(12 * min + TrackerWatch.FORGET_MS - 1).map { it.id })
        assertNull(later.at(1_200.0, 13))
        // ...until it hasn't been heard for too long.
        val muchLater = TrackerWatch()
        muchLater.restore(later.save(13 * min), 13 * min + TrackerWatch.FORGET_MS + 1)
        assertTrue(muchLater.save(13 * min + TrackerWatch.FORGET_MS + 1).tracks.isEmpty())
    }
}
