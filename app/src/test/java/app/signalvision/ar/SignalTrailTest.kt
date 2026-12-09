package app.signalvision.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun oldestOrbsGoFirstWhenFull() {
        val t = SignalTrail(maxOrbs = 3)
        for (i in 0 until 5) t.add(at(i.toFloat()), at(i.toFloat()), -50 - i, i.toLong())
        assertEquals(listOf(-52, -53, -54), t.orbs().map { it.rssi })
    }
}
