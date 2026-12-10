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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.signalvision.ar.Vec3
import app.signalvision.data.RttRanger
import app.signalvision.locate.Instruction
import app.signalvision.locate.Move
import app.signalvision.signals.Assessment
import app.signalvision.signals.RssiSample
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.ui.ar.TargetBar
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.locate.ArMode
import app.signalvision.ui.locate.LocateOverlay
import app.signalvision.ui.locate.LocateUi
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.SignalVisionTheme
import org.junit.Rule
import org.junit.Test

/** The Locate screen in each of its steps. Record with `./gradlew :app:recordPaparazziDebug --tests '*LocateScreenshotTest*'`. */
class LocateScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    @Test
    fun turn() = shot(
        LocateUi(
            tracking = true,
            hint = null,
            hasTarget = true,
            instruction = Instruction(
                Move.SPIN,
                sectorsDone = listOf(true, true, true, false, false, false, true, true),
                turnDegPerSec = 30f
            ),
            arrowDeg = -40f,
            spreadDeg = 70f,
            facingDeg = 20f,
            live = RssiSample(0, -63),
            readings = 30
        )
    )

    @Test
    fun walk() = shot(
        LocateUi(
            tracking = true,
            hint = null,
            hasTarget = true,
            instruction = Instruction(Move.WALK, heading = Vec3(1f, 0f, 0f), metresLeft = 2.4f),
            arrowDeg = 24f,
            spreadDeg = 18f,
            distanceM = 3.6f,
            distanceLowM = 2.5f,
            distanceHighM = 5.2f,
            live = RssiSample(0, -58),
            readings = 120,
            rtt = RttRanger.Status.RANGING,
            ranges = 40
        )
    )

    @Test
    fun stepAside() = shot(
        LocateUi(
            tracking = true,
            hint = null,
            hasTarget = true,
            instruction = Instruction(Move.STEP_ASIDE, heading = Vec3(0f, 0f, 1f), metresLeft = 1.8f),
            arrowDeg = -90f,
            spreadDeg = 80f,
            distanceM = 6f,
            live = RssiSample(0, -71),
            readings = 60
        )
    )

    @Test
    fun found() = shot(
        LocateUi(
            tracking = true,
            hint = null,
            hasTarget = true,
            instruction = Instruction(Move.FOUND),
            arrowDeg = 5f,
            spreadDeg = 60f,
            distanceM = 0.5f,
            live = RssiSample(0, -41),
            readings = 300
        )
    )

    private fun shot(ui: LocateUi) = paparazzi.snapshot {
        SignalVisionTheme {
            Column(Modifier.fillMaxSize().background(Blackout.Black)) {
                Box(Modifier.weight(1f).fillMaxWidth().background(fakeCamera)) {
                    LocateOverlay(ui)
                    Column(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TargetBar(target, true, {}, {}, {})
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Segmented(ArMode.entries, ArMode.LOCATE, { it.label }, {}, Modifier.width(220.dp))
                    }
                }
                NavBar(Tab.AR) {}
            }
        }
    }

    private val fakeCamera = Brush.verticalGradient(listOf(Color(0xFF3A3530), Color(0xFF26292E), Color(0xFF1A1C1F)))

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
