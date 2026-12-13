package app.signalvision.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardStatusTest {
    private val now = 1_700_000_000_000L
    private val min = 60_000L

    @Test
    fun summarySaysWhenItLastLooked() {
        assertEquals("Off", GuardStatus().summary(now))
        assertEquals("On · first check within 15 min", GuardStatus(enabled = true).summary(now))
        assertEquals("Checked just now · no trackers nearby", GuardStatus(true, now - 20_000).summary(now))
        assertEquals("Checked 12 min ago · 1 tracker nearby", GuardStatus(true, now - 12 * min, 1).summary(now))
        assertEquals("Checked 3 h ago · 2 trackers nearby", GuardStatus(true, now - 190 * min, 2).summary(now))
        assertEquals("Checked 3 days ago · no trackers nearby", GuardStatus(true, now - 3 * 24 * 60 * min).summary(now))
    }

    @Test
    fun overdueOnlyWhenOnAndLongSilent() {
        assertFalse(GuardStatus(false, now - 10 * 60 * min).overdue(now))
        assertFalse(GuardStatus(true, null).overdue(now))
        assertFalse(GuardStatus(true, now - 2 * 60 * min).overdue(now))
        assertTrue(GuardStatus(true, now - 4 * 60 * min).overdue(now))
    }
}
