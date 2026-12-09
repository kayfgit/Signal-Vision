package app.signalvision.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetTrackerTest {
    @Test
    fun `magnitude of the field vector`() {
        assertEquals(50f, MagnetTracker().update(30f, 40f, 0f).microTesla, 0.001f)
    }

    @Test
    fun `a sudden jump is a spike, a slow drift is not`() {
        val t = MagnetTracker()
        repeat(100) { t.update(0f, 0f, 45f) }
        assertTrue(t.update(0f, 0f, 80f).spike)
        val drift = MagnetTracker()
        var r = drift.update(0f, 0f, 45f)
        for (i in 1..2000) r = drift.update(0f, 0f, 45f + i * 0.005f) // +10 µT over 2000 readings
        assertFalse(r.spike)
    }

    @Test
    fun `reset takes the current field as the background`() {
        val t = MagnetTracker()
        repeat(10) { t.update(0f, 0f, 45f) }
        t.resetBaseline()
        assertEquals(0f, t.update(0f, 0f, 90f).delta, 0.001f)
    }
}
