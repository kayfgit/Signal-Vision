package app.signalvision.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceCloudTest {
    @Test fun samePatchOfWallIsStoredOnce() {
        val c = SurfaceCloud(voxelMeters = 0.1f)
        assertTrue(c.add(1.01f, 0.01f, -2.05f))
        assertFalse(c.add(1.05f, 0.03f, -2.08f))
        assertTrue(c.add(1.2f, 0.01f, -2.05f))
        assertTrue(c.add(-1.01f, 0.01f, -2.05f)) // negative side doesn't collide with positive
        assertEquals(3, c.count)
        assertEquals(SurfaceCloud.UNKNOWN, c.strengths[0])
    }

    @Test fun recolourAndCapacity() {
        val c = SurfaceCloud(voxelMeters = 0.1f, capacity = 2)
        c.add(0f, 0f, 0f)
        c.add(1f, 0f, 0f)
        assertFalse(c.add(2f, 0f, 0f))
        val before = c.version
        c.recolor { x, _, _ -> x }
        assertEquals(1f, c.strengths[1], 0f)
        assertTrue(c.version > before)
        c.clear()
        assertEquals(0, c.count)
        assertTrue(c.add(0f, 0f, 0f))
    }
}
