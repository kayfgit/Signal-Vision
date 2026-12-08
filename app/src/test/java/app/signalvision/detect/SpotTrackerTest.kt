package app.signalvision.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotTrackerTest {
    private fun spot(x: Float, y: Float, color: SpotColor = SpotColor.WHITE) = Spot(x, y, 0.01f, 255, 200, 5, color)

    @Test fun steadySpotIsConfirmedOnlyAfterEnoughFrames() {
        val t = SpotTracker(ScanMode.IR)
        repeat(SpotTracker.MIN_AGE - 1) { assertTrue(t.update(listOf(spot(0.5f, 0.5f))).isEmpty()) }
        val c = t.update(listOf(spot(0.5f, 0.5f))).single()
        assertEquals(0.5f, c.x, 0.001f)
        assertTrue(c.confidence > 0.8f)
    }

    @Test fun purpleIsMoreConfidentThanWhite() {
        val purple = SpotTracker(ScanMode.IR)
        val white = SpotTracker(ScanMode.IR)
        var cp = emptyList<Candidate>()
        var cw = emptyList<Candidate>()
        repeat(20) {
            cp = purple.update(listOf(spot(0.3f, 0.3f, SpotColor.PURPLE)))
            cw = white.update(listOf(spot(0.3f, 0.3f)))
        }
        assertTrue(cp.single().confidence > cw.single().confidence)
    }

    @Test fun toleratesHandShakeAndBriefDropouts() {
        val t = SpotTracker(ScanMode.IR)
        var out = emptyList<Candidate>()
        for (i in 0 until 20) {
            val jitter = if (i % 2 == 0) 0.01f else -0.01f
            out = t.update(if (i % 5 == 4) emptyList() else listOf(spot(0.5f + jitter, 0.5f - jitter)))
        }
        assertEquals(1, out.size)
    }

    @Test fun flickeringOrWanderingSpotsAreNotConfirmed() {
        val t = SpotTracker(ScanMode.IR)
        var out = emptyList<Candidate>()
        for (i in 0 until 40) {
            val spots = if (i % 3 == 0) listOf(spot(0.2f, 0.2f)) else emptyList() // seen 1 frame in 3
            out = t.update(spots + spot((i % 10) / 10f, 0.8f)) // jumps across the frame
        }
        assertTrue(out.isEmpty())
    }

    @Test fun irModeIgnoresColouredLights() {
        val t = SpotTracker(ScanMode.IR)
        var out = emptyList<Candidate>()
        repeat(30) { out = t.update(listOf(spot(0.5f, 0.5f, SpotColor.COLORED))) }
        assertTrue(out.isEmpty())
    }

    @Test fun spotThatDisappearsIsDropped() {
        val t = SpotTracker(ScanMode.IR)
        repeat(20) { t.update(listOf(spot(0.5f, 0.5f))) }
        repeat(SpotTracker.MAX_MISSED + 1) { t.update(emptyList()) }
        assertEquals(0, t.trackCount)
    }

    /** Torch on for [phaseFrames] frames, off for as many, repeated; [visibleWhenOff] decides whether the spot stays lit. */
    private fun runBlink(visibleWhenOff: Boolean, phaseFrames: Int = 6, cycles: Int = 5): List<Candidate> {
        val t = SpotTracker(ScanMode.GLINT_BLINK)
        var out = emptyList<Candidate>()
        for (i in 0 until phaseFrames * 2 * cycles) {
            val on = (i / phaseFrames) % 2 == 0
            val phase = when (i % phaseFrames) {
                0 -> TorchPhase.TRANSITION
                else -> if (on) TorchPhase.ON else TorchPhase.OFF
            }
            val visible = on || visibleWhenOff
            out = t.update(if (visible) listOf(spot(0.4f, 0.6f)) else emptyList(), phase)
        }
        return out
    }

    @Test fun blinkModeConfirmsGlintsThatFollowTheTorch() {
        val c = runBlink(visibleWhenOff = false).single()
        assertTrue(c.confidence > 0.8f)
    }

    @Test fun blinkModeKeepsGlintsThroughLongTorchOffPhases() {
        // At 30 fps with a 1 s blink, the glint is gone for ~30 frames in a row: that's expected, not a loss.
        val c = runBlink(visibleWhenOff = false, phaseFrames = 30, cycles = 3).single()
        assertTrue(c.confidence > 0.8f)
    }

    @Test fun blinkModeRejectsLightsThatStayOnWithoutTheTorch() {
        assertTrue(runBlink(visibleWhenOff = true).isEmpty())
    }
}
