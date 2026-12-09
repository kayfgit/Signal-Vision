package app.signalvision.ar

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowTest {
    @Test fun brightestAtThePeakAndOutBeyondTheFalloff() {
        assertEquals(1f, Glow.of(-50f, peak = -50f), 0f)
        assertEquals(0f, Glow.of(-50f - Glow.FALLOFF_DB, peak = -50f), 0f)
        assertEquals(0f, Glow.of(-70f, peak = -50f), 0f)
        val mid = Glow.of(-50f - Glow.FALLOFF_DB / 2, peak = -50f)
        assertTrue(mid > 0.2f && mid < 0.8f)
    }

    @Test fun unknownDotsStayInvisible() {
        assertEquals(0f, Glow.of(SurfaceCloud.UNKNOWN, peak = -50f), 0f)
        assertEquals(0f, Glow.of(-50f, peak = SurfaceCloud.UNKNOWN), 0f)
    }

    /** A 6 × 2.5 m wall at z = -3, dots every 10 cm. */
    private fun wall(): SurfaceCloud {
        val c = SurfaceCloud(voxelMeters = 0.05f)
        for (ix in -30..30) for (iy in 0..25) c.add(ix * 0.1f, iy * 0.1f, -3f)
        return c
    }

    private fun lit(c: SurfaceCloud): List<Vec3> {
        val peak = c.peakLevel()
        return (0 until c.count).filter { Glow.of(c.levels[it], peak) > 0f }
            .map { Vec3(c.positions[it * 3], c.positions[it * 3 + 1], c.positions[it * 3 + 2]) }
    }

    @Test fun aSourceNearTheWallLightsAPatchRightBehindIt() {
        val c = wall()
        val fit = SourceFit(Vec3(1f, 1.2f, -2.6f), rssiAt1m = -40f, exponent = 2.5f, rmsDb = 2f, readings = 30)
        val field = SignalField(fit, emptyList())
        c.recolor(levelAt = field::levelAt)
        val glowing = lit(c)
        assertTrue("only a small patch lights up: ${glowing.size}/${c.count}", glowing.size in 1..c.count / 20)
        for (p in glowing) assertTrue("$p is too far from the source", hypot(p.x - 1f, p.y - 1.2f) < 0.5f)
    }

    @Test fun aSourceBehindTheWallLightsABiggerPatchCentredOnIt() {
        val c = wall()
        // Mid-height of the wall, so the ~1.7 m patch isn't cut off by the floor or ceiling.
        val fit = SourceFit(Vec3(-1f, 1.25f, -5f), rssiAt1m = -40f, exponent = 2.5f, rmsDb = 2f, readings = 30)
        c.recolor(levelAt = SignalField(fit, emptyList())::levelAt)
        val glowing = lit(c)
        assertTrue(glowing.size > 20)
        assertEquals(-1f, glowing.map { it.x }.average().toFloat(), 0.15f)
        assertEquals(1.25f, glowing.map { it.y }.average().toFloat(), 0.15f)
    }

    @Test fun whenTheSignalIsTheSameEverywhereEverythingKnownGlows() {
        // No direction yet: an even glow rather than a made-up hotspot.
        val c = wall()
        c.recolor { _, _, _ -> -60f }
        assertEquals(c.count, lit(c).size)
    }
}
