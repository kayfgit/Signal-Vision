package app.signalvision.ui

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.signalvision.signals.Assessment
import app.signalvision.signals.DeviceType
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.TrackerAlert
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.signals.ListHeader
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.signals.SourceRow
import app.signalvision.ui.signals.TrackerBanner
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.SignalVisionTheme
import org.junit.Rule
import org.junit.Test

/** The Signals list warning about a tracker that follows you. Record with `./gradlew :app:recordPaparazziDebug --tests '*TrackerScreenshotTest*'`. */
class TrackerScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    @Test
    fun followed() = paparazzi.snapshot {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoResults) { Content() }
    }

    @Composable
    private fun Content() {
        SignalVisionTheme {
            Column(Modifier.fillMaxSize().background(Blackout.Black)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
                        ListHeader(sources, onAbout = {})
                        TrackerBanner(
                            TrackerAlert(
                                "BLE:tag",
                                "AirTag",
                                places = 4,
                                spanMeters = 1_240.0,
                                durationMs = 23 * 60_000L,
                                firstSeenWallMs = 0
                            ),
                            Modifier.padding(top = 12.dp),
                            onFind = {},
                            onMine = {}
                        )
                        Segmented(
                            SignalsViewModel.Filter.entries,
                            SignalsViewModel.Filter.ALL,
                            { it.label },
                            {},
                            Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)
                        )
                        sources.forEach { SourceRow(it) {} }
                    }
                }
                NavBar(Tab.SIGNALS) {}
            }
        }
    }

    private object NoResults : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) = Unit
        }
    }

    private val sources = listOf(
        source("tag", "AirTag", DeviceType.TRACKER, "Apple", -66f),
        source("buds", "AirPods Pro", DeviceType.EARBUDS, "Apple", -58f),
        source("tile", "Tile tracker", DeviceType.TRACKER, "Tile", -81f)
    )

    private fun source(id: String, label: String, type: DeviceType, maker: String, rssi: Float) = SignalSource(
        id = "BLE:$id",
        kind = SignalKind.BLE,
        address = "6E:1F:22:00:00:0${id.length}",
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
        connected = false,
        identity = Identity(label, type, maker, "fp-$id", Identity.MODEL)
    )
}
