package app.signalvision.ui.ar

import app.signalvision.locate.Instruction
import app.signalvision.locate.Move
import app.signalvision.signals.Assessment
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.ui.locate.LocateUi
import org.junit.Assert.assertEquals
import org.junit.Test

/** The AR card only talks about "the colour" when there is colour to see. */
class LegendTextTest {
    private fun ui(move: Move, sure: Float) =
        LocateUi(tracking = true, hint = null, hasTarget = true, distanceM = 2.4f, instruction = Instruction(move), glowSure = sure)

    @Test
    fun whileUnsureTheCardSaysTheColourIsStillComing() {
        assertEquals("Keep turning slowly. The colour appears once it's narrowed down", legendText(ui(Move.SPIN, 0.1f), target))
        assertEquals("Walk toward the marker · about 2.4 m", legendText(ui(Move.WALK, 0.1f), target))
    }

    @Test
    fun onceSureItPointsAtTheColour() {
        assertEquals("Keep turning slowly to sharpen the colour", legendText(ui(Move.SPIN, 1f), target))
        assertEquals("Walk toward the colour · about 2.4 m", legendText(ui(Move.WALK, 0.8f), target))
    }

    private val target = SignalSource(
        id = "BLE:AA",
        kind = SignalKind.BLE,
        address = "AA:BB:CC:00:00:03",
        name = "iPad",
        vendor = null,
        assessment = Assessment.NONE,
        rssi = -73,
        smoothedRssi = -73f,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = true,
        connected = false
    )
}
