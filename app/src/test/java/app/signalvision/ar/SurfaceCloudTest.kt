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
        assertEquals(SurfaceCloud.UNKNOWN, c.levels[0])
    }

    @Test fun remembersWhenEachDotWasFound() {
        val c = SurfaceCloud(voxelMeters = 0.1f)
        c.add(0f, 0f, 0f, timeSec = 1.5f)
        c.add(1f, 0f, 0f, timeSec = 4f)
        assertEquals(1.5f, c.births[0], 0f)
        assertEquals(4f, c.births[1], 0f)
    }

    @Test fun peakIgnoresUnknownDots() {
        val c = SurfaceCloud(voxelMeters = 0.1f)
        assertEquals(SurfaceCloud.UNKNOWN, c.peakLevel())
        c.add(0f, 0f, 0f)
        c.add(1f, 0f, 0f)
        c.add(2f, 0f, 0f)
        assertEquals(SurfaceCloud.UNKNOWN, c.peakLevel())
        c.recolor { x, _, _ -> if (x < 0.5f) SurfaceCloud.UNKNOWN else -60f - x }
        assertEquals(-61f, c.peakLevel(), 0f)
    }

    @Test fun tracksWhatTheGpuNeeds() {
        val c = SurfaceCloud(voxelMeters = 0.1f, capacity = 3)
        c.add(0f, 0f, 0f)
        c.add(1f, 0f, 0f)
        assertEquals(0, c.positionsUploaded)
        assertEquals(0 to 2, c.dirtyFrom to c.dirtyTo)
        c.markUploaded()
        assertEquals(2, c.positionsUploaded)
        assertTrue(c.dirtyFrom >= c.dirtyTo)

        c.recolor(from = 1) { x, _, _ -> x }
        assertEquals(1f, c.levels[1], 0f)
        assertEquals(SurfaceCloud.UNKNOWN, c.levels[0])
        assertEquals(1 to 2, c.dirtyFrom to c.dirtyTo)
        c.add(2f, 0f, 0f)
        assertEquals(1 to 3, c.dirtyFrom to c.dirtyTo)
        assertFalse(c.add(3f, 0f, 0f)) // full

        c.clear()
        assertEquals(0, c.count)
        assertTrue(c.add(0f, 0f, 0f))
    }
}
