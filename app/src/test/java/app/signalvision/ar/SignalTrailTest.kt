package app.signalvision.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalTrailTest {
    private fun at(x: Float, z: Float = 0f) = Vec3(x, 0f, z)

    @Test fun nearbyReadingsUpdateInsteadOfPilingUp() {
        val t = SignalTrail()
        assertTrue(t.add(at(0f), at(0f), -60, 0))
        assertFalse(t.add(at(0.1f), at(0.1f), -70, 1))
        assertEquals(1, t.size())
        assertEquals(-65, t.orbs().single().rssi)
        assertTrue(t.add(at(1f), at(1f), -60, 2))
        assertEquals(2, t.size())
    }

    @Test fun noPeakUntilYouHaveWalkedAround() {
        // Plenty of readings, but all within 1 m: not enough to say where the signal peaks.
        val small = SignalTrail(spacingMeters = 0.01f)
        for (i in 0 until 20) small.add(at(i * 0.05f), at(i * 0.05f), -60, i.toLong())
        assertNull(small.peak())
        // Far apart, but too few readings.
        val few = SignalTrail()
        for (i in 0 until 3) few.add(at(i * 2f), at(i * 2f), -60, i.toLong())
        assertNull(few.peak())
    }

    @Test fun peakLeansTowardsTheStrongestSpot() {
        val t = SignalTrail()
        // Walk along x from 0 to 6 m; the source is near x = 5 (strongest there).
        for (i in 0..12) {
            val x = i * 0.5f
            val rssi = (-40 - 6 * kotlin.math.abs(x - 5f)).toInt()
            t.add(at(x), at(x), rssi, i.toLong())
        }
        val p = t.peak()!!
        assertEquals(5f, p.position.x, 0.6f)
        assertEquals(-40, p.rssi)
        assertTrue(p.spreadMeters >= 6f)
    }

    @Test fun oldestOrbsGoFirstWhenFull() {
        val t = SignalTrail(maxOrbs = 3)
        for (i in 0 until 5) t.add(at(i.toFloat()), at(i.toFloat()), -50 - i, i.toLong())
        assertEquals(listOf(-52, -53, -54), t.orbs().map { it.rssi })
    }
}
