package app.signalvision.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorchClockTest {
    @Test fun onlyBlinkModeHasPhases() {
        assertEquals(TorchPhase.NONE, TorchClock.phase(ScanMode.IR, torchOn = false, msSinceSwitch = 5_000))
        assertEquals(TorchPhase.NONE, TorchClock.phase(ScanMode.GLINT_STEADY, torchOn = true, msSinceSwitch = 5_000))
    }

    @Test fun framesRightAfterASwitchAreIgnored() {
        assertEquals(TorchPhase.TRANSITION, TorchClock.phase(ScanMode.GLINT_BLINK, torchOn = true, msSinceSwitch = 50))
        assertEquals(TorchPhase.ON, TorchClock.phase(ScanMode.GLINT_BLINK, torchOn = true, msSinceSwitch = 400))
        assertEquals(TorchPhase.OFF, TorchClock.phase(ScanMode.GLINT_BLINK, torchOn = false, msSinceSwitch = 400))
    }

    @Test fun eachPhaseLeavesUsableFrames() {
        // At least ~10 settled frames per phase at 30 fps, so one blink cycle can already score a glint.
        assertTrue((TorchClock.BLINK_MS - TorchClock.SETTLE_MS) * 30 / 1000 >= SpotTracker.MIN_PHASE_FRAMES * 2)
    }
}
