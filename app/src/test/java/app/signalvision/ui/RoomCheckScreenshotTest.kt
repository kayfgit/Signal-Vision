package app.signalvision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.signalvision.roomcheck.Answer
import app.signalvision.roomcheck.RadioSweep
import app.signalvision.roomcheck.RoomCheck
import app.signalvision.roomcheck.Step
import app.signalvision.signals.Assessment
import app.signalvision.signals.DeviceType
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import app.signalvision.ui.roomcheck.IntroContent
import app.signalvision.ui.roomcheck.OpticalGuide
import app.signalvision.ui.roomcheck.Page
import app.signalvision.ui.roomcheck.RadioContent
import app.signalvision.ui.roomcheck.ResultContent
import app.signalvision.ui.roomcheck.RoomCheckViewModel
import app.signalvision.ui.signals.BannerInfo
import app.signalvision.ui.signals.Fix
import app.signalvision.ui.theme.SignalVisionTheme
import org.junit.Rule
import org.junit.Test

/** The room check's screens. Record with `./gradlew :app:recordPaparazziDebug --tests '*RoomCheckScreenshotTest*'`. */
class RoomCheckScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    @Test
    fun intro() = shot { Page({}) { IntroContent {} } }

    @Test
    fun listening() = shot {
        Page({}, label = "1 of 3") {
            RadioContent(
                RoomCheckViewModel.RadioState(elapsedMs = 22_000, heard = 27, cameraLike = 1, trackers = 0),
                listOf(BannerInfo("Wi-Fi updates slowly (Android limit)", null, Fix.NONE)),
                onFix = {},
                onDone = {},
                onSkip = {}
            )
        }
    }

    @Test
    fun lensStep() = shot {
        // A dim room stands in for the camera picture.
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A2622), Color(0xFF14110F)))).statusBarsPadding()
        ) {
            OpticalGuide(
                Step.LENS,
                marked = 2,
                warning = null,
                onAnswer = {},
                onClose = {},
                onSwitchCamera = null,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    @Test
    fun somethingToCheck() = shot {
        val sweep = RadioSweep()
        sweep.offer(
            listOf(
                wifi("IPC365-7F2A", -52f, Suspicion.LIKELY, "Name looks like an IP camera"),
                wifi("Casa_Praia_5G", -41f),
                tag(-63f)
            )
        )
        val report = RoomCheck.report(sweep.findings(), sweep.heard, false, Answer.NOTHING, Answer.SKIPPED)
        Page({}) { ResultContent(report, "13 Dec 2026, 14:05", {}, {}, {}, {}) }
    }

    @Test
    fun nothingFound() = shot {
        val report = RoomCheck.report(emptyList(), 23, false, Answer.NOTHING, Answer.NOTHING)
        Page({}) { ResultContent(report, "13 Dec 2026, 14:05", {}, {}, {}, {}) }
    }

    private fun shot(content: @Composable () -> Unit) = paparazzi.snapshot { SignalVisionTheme { content() } }

    private fun wifi(name: String, rssi: Float, level: Suspicion = Suspicion.NONE, reason: String = "") = SignalSource(
        id = "WIFI:$name",
        kind = SignalKind.WIFI,
        address = "00:12:34:56:78:9A",
        name = name,
        vendor = null,
        assessment = if (level == Suspicion.NONE) Assessment.NONE else Assessment(level, listOf(reason)),
        rssi = rssi.toInt(),
        smoothedRssi = rssi,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = 2437,
        txPower = null,
        privateAddress = false
    )

    private fun tag(rssi: Float) = SignalSource(
        id = "BLE:tag",
        kind = SignalKind.BLE,
        address = "6E:1F:22:00:00:01",
        name = null,
        vendor = null,
        assessment = Assessment.NONE,
        rssi = rssi.toInt(),
        smoothedRssi = rssi,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = true,
        identity = Identity("AirTag", DeviceType.TRACKER, "Apple", "fp", Identity.MODEL)
    )
}
