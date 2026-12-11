package app.signalvision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.signalvision.locate.Instruction
import app.signalvision.locate.Move
import app.signalvision.signals.Assessment
import app.signalvision.signals.RssiSample
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.ui.ar.Legend
import app.signalvision.ui.ar.TargetBar
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.locate.ArMode
import app.signalvision.ui.locate.LocateOverlay
import app.signalvision.ui.locate.LocateUi
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.SignalVisionTheme
import org.junit.Rule
import org.junit.Test

/**
 * Locate on its own (no camera picture behind it), and the AR view's glow legend on a phone without
 * depth. Record with `./gradlew :app:recordPaparazziDebug --tests '*LocateNoCameraScreenshotTest*'`.
 */
class LocateNoCameraScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    @Test
    fun turnWithoutCamera() = paparazzi.snapshot {
        SignalVisionTheme {
            Column(Modifier.fillMaxSize().background(Blackout.Black)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LocateOverlay(
                        LocateUi(
                            tracking = true,
                            hint = null,
                            hasTarget = true,
                            instruction = Instruction(
                                Move.SPIN,
                                sectorsDone = listOf(true, true, true, true, false, false, false, true),
                                turnDegPerSec = 30f
                            ),
                            arrowDeg = 70f,
                            spreadDeg = 60f,
                            facingDeg = -30f,
                            live = RssiSample(0, -66),
                            readings = 42
                        )
                    )
                    Top()
                    Bottom(ArMode.LOCATE)
                }
                NavBar(Tab.AR) {}
            }
        }
    }

    @Test
    fun glowLegendWithoutDepth() = paparazzi.snapshot {
        SignalVisionTheme {
            Column(Modifier.fillMaxSize().background(Blackout.Black)) {
                Box(Modifier.weight(1f).fillMaxWidth().background(Blackout.SurfaceHigh)) {
                    Top()
                    Column(
                        Modifier.align(Alignment.BottomCenter).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Legend(
                            Modifier,
                            LocateUi(
                                tracking = true,
                                hint = null,
                                hasTarget = true,
                                distanceM = 2.4f,
                                readings = 64,
                                instruction = Instruction(Move.WALK)
                            ),
                            target,
                            depthOn = false
                        )
                        Segmented(ArMode.entries, ArMode.AR, { it.label }, {}, Modifier.width(220.dp))
                    }
                }
                NavBar(Tab.AR) {}
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Top() {
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TargetBar(target, true, {}, {}, {})
        }
    }

    @androidx.compose.runtime.Composable
    private fun androidx.compose.foundation.layout.BoxScope.Bottom(mode: ArMode) {
        Column(Modifier.align(Alignment.BottomCenter).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Segmented(ArMode.entries, mode, { it.label }, {}, Modifier.width(220.dp))
        }
    }

    private val target = SignalSource(
        id = "BLE:AA",
        kind = SignalKind.BLE,
        address = "AA:BB:CC:00:00:03",
        name = "Galaxy Buds2",
        vendor = null,
        assessment = Assessment.NONE,
        rssi = -61,
        smoothedRssi = -61f,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = true,
        connected = false
    )
}
