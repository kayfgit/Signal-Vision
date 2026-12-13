package app.signalvision.ui

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.signalvision.ar.Vec3
import app.signalvision.data.Camera
import app.signalvision.detect.ScanMode
import app.signalvision.detect.Sensitivity
import app.signalvision.locate.Instruction
import app.signalvision.locate.Move
import app.signalvision.log.Recording
import app.signalvision.log.SourceEstimate
import app.signalvision.log.SourceSummary
import app.signalvision.signals.Assessment
import app.signalvision.signals.RssiSample
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import app.signalvision.signals.Trend
import app.signalvision.signals.Vendor
import app.signalvision.signals.VendorCategory
import app.signalvision.ui.ar.Chip
import app.signalvision.ui.ar.Legend
import app.signalvision.ui.ar.TargetBar
import app.signalvision.ui.common.Notice
import app.signalvision.ui.common.RoundButton
import app.signalvision.ui.common.ScreenHeader
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.detect.DetectViewModel
import app.signalvision.ui.detect.ScannerControls
import app.signalvision.ui.detect.StatusPill
import app.signalvision.ui.extras.ExtraTool
import app.signalvision.ui.extras.UwbCard
import app.signalvision.ui.locate.LocateUi
import app.signalvision.ui.log.EstimatedSource
import app.signalvision.ui.log.RecordFab
import app.signalvision.ui.log.RecordingBanner
import app.signalvision.ui.log.SignalLogCard
import app.signalvision.ui.signals.EmptyState
import app.signalvision.ui.signals.FinderPanel
import app.signalvision.ui.signals.ListHeader
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.signals.SourceRow
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.SignalVisionTheme
import org.junit.Rule
import org.junit.Test

/**
 * Renders the main screens with sample data, so the look can be checked without a phone.
 * `./gradlew :app:recordPaparazziDebug` writes the images to app/src/test/snapshots;
 * `./gradlew :app:verifyPaparazziDebug` fails if a screen no longer matches them.
 */
class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    @Test
    fun signals() = shot {
        Screen(Tab.SIGNALS) {
            ListHeader(sources, onAbout = {})
            Notice("Wi-Fi updates slowly (Android limit)", Modifier.padding(top = 8.dp), color = Blackout.TextDim)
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

    @Test
    fun signalsEmpty() = shot {
        Screen(Tab.SIGNALS) {
            ListHeader(emptyList(), onAbout = {})
            Notice("Bluetooth is off", Modifier.padding(top = 8.dp), action = "Turn on")
            Segmented(
                SignalsViewModel.Filter.entries,
                SignalsViewModel.Filter.FLAGGED,
                { it.label },
                {},
                Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)
            )
            EmptyState(scanning = true, filter = SignalsViewModel.Filter.FLAGGED)
        }
    }

    @Test
    fun finder() = shot {
        val s = sources[1]
        Screen(Tab.SIGNALS) {
            ScreenHeader(s.name!!, subtitle = "Wi-Fi · TP-Link")
            FinderPanel(
                SignalsViewModel.FinderState(
                    source = s,
                    strength = 0.72f,
                    trend = Trend.WARMER,
                    distanceMeters = 3f,
                    history = (0 until 40).map { RssiSample(it * 1_500L, -80 + (it * 0.7).toInt() + (it % 5)) },
                    lost = false,
                    msSinceSeen = 0
                )
            )
        }
    }

    @Test
    fun map() = shot {
        Screen(Tab.MAP, padded = false) {
            Box(Modifier.fillMaxSize().background(fakeMap)) {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Hud(ScanStatus.Idle, 12, {}, {})
                    RecordingBanner(
                        Recording.State(active = true, startedAtMs = 0L, samples = 1234, signals = 56, gpsReady = true),
                        clock = { 252_000L }
                    )
                }
                MapButtons()
            }
        }
    }

    @Test
    fun mapZoomedOut() = shot {
        Screen(Tab.MAP, padded = false) {
            Box(Modifier.fillMaxSize().background(fakeMap)) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hud(ScanStatus.Counted(357_446), 0, {}, {})
                }
                MapButtons()
            }
        }
    }

    @Test
    fun mapCamera() = shot {
        Screen(Tab.MAP, padded = false) {
            Box(Modifier.fillMaxSize().background(fakeMap)) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hud(ScanStatus.Scanning, 0, {}, {})
                }
                CameraDetailCard(
                    camera = Camera(
                        "node/1",
                        52.0,
                        4.0,
                        mapOf(
                            "surveillance:type" to "camera",
                            "camera:type" to "dome",
                            "camera:direction" to "225",
                            "surveillance" to "public",
                            "operator" to "City of Utrecht"
                        )
                    ),
                    userLocation = null,
                    onClose = {},
                    onOpenOsm = {},
                    onDirections = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    @Test
    fun mapSignal() = shot {
        Screen(Tab.MAP, padded = false) {
            Box(Modifier.fillMaxSize().background(fakeMap)) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hud(ScanStatus.Error("timeout"), 0, {}, {})
                }
                SignalLogCard(
                    item = EstimatedSource(
                        SourceSummary("w/1", "WIFI", "aa", "Tapo_Cam_3F2A", "TP-Link", 2, 0, 340, -48),
                        SourceEstimate(52.0, 4.0, 4f, 12f, null, 52.0, 4.0, -48, emptyList())
                    ),
                    onClose = {},
                    onDirections = {},
                    onDelete = {},
                    onMarkCamera = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    @Test
    fun ar() = shot {
        Screen(Tab.AR, padded = false) {
            Box(Modifier.fillMaxSize().background(fakeCamera)) {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TargetBar(sources[1], true, {}, {}, {})
                    Chip("3 cameras · 1 signals nearby", Blackout.TextDim)
                }
                Legend(
                    Modifier.align(Alignment.BottomCenter).padding(14.dp),
                    LocateUi(
                        tracking = true,
                        hint = null,
                        hasTarget = true,
                        instruction = Instruction(Move.STEP_ASIDE, heading = Vec3(1f, 0f, 0f), metresLeft = 1.5f),
                        distanceM = 3.2f,
                        readings = 24
                    ),
                    sources[1],
                    depthOn = true
                )
            }
        }
    }

    @Test
    fun scanner() = shot {
        Screen(Tab.OPTICAL, padded = false) {
            Box(Modifier.fillMaxSize().background(fakeCamera)) {
                Box(Modifier.fillMaxWidth().statusBarsPadding().padding(14.dp), contentAlignment = Alignment.TopCenter) {
                    StatusPill(DetectViewModel.Analysis(fps = 30f), ScanMode.IR)
                }
                ScannerControls(null, ScanMode.IR, Sensitivity.NORMAL, false, false, {}, {}, {}, {}, Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    @Test
    fun extras() = shot {
        Screen(Tab.EXTRAS) {
            ScreenHeader("Extras", subtitle = "Experimental · listen only")
            Segmented(ExtraTool.entries, ExtraTool.UWB, { it.label }, {}, Modifier.fillMaxWidth().padding(vertical = 12.dp))
            UwbCard(has = true)
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun shot(content: @Composable () -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoResults) {
            SignalVisionTheme(content)
        }
    }

    @Composable
    private fun Screen(tab: Tab, padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxSize().background(Blackout.Black)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    if (padded) Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp) else Modifier.fillMaxSize(),
                    content = content
                )
            }
            NavBar(tab) {}
        }
    }

    @Composable
    private fun BoxScope.MapButtons() {
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End
        ) {
            RoundButton(Icons.Outlined.Layers, "Layers", {})
            RoundButton(Icons.Outlined.Timeline, "Signal log", {})
            RoundButton(Icons.Outlined.AddLocationAlt, "Add", {})
            RecordFab(Recording.State(), {})
            RoundButton(Icons.Outlined.NearMe, "My location", {}, size = 54.dp)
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

    private val fakeMap = Brush.linearGradient(listOf(Color(0xFF15171A), Color(0xFF0B0C0E), Color(0xFF1C1E21)))
    private val fakeCamera = Brush.verticalGradient(listOf(Color(0xFF3A3530), Color(0xFF26292E), Color(0xFF1A1C1F)))

    private val sources = listOf(
        source("1", SignalKind.WIFI, "Home-5G", -42f, vendor = null, connected = true, mhz = 5180),
        source("2", SignalKind.WIFI, "Tapo_Cam_3F2A", -58f, vendor = Vendor("TP-Link", VendorCategory.CAMERA), level = Suspicion.LIKELY),
        source("3", SignalKind.BLE, "Galaxy Buds2", -61f),
        source("4", SignalKind.WIFI, "Vodafone-A81C", -70f, mhz = 2437),
        source("5", SignalKind.BLE, null, -74f, vendor = Vendor("Xiaomi", VendorCategory.MIXED), level = Suspicion.POSSIBLE),
        source("6", SignalKind.WIFI, null, -83f, mhz = 5500),
        source("7", SignalKind.BLE, "Mi Band 7", -88f)
    )

    private fun source(
        id: String,
        kind: SignalKind,
        name: String?,
        rssi: Float,
        vendor: Vendor? = null,
        level: Suspicion = Suspicion.NONE,
        connected: Boolean = false,
        mhz: Int? = null
    ) = SignalSource(
        id = id,
        kind = kind,
        address = "AA:BB:CC:00:00:0$id",
        name = name,
        vendor = vendor,
        assessment = if (level == Suspicion.NONE) Assessment.NONE else Assessment(level, listOf("Name looks like a TP-Link Tapo camera")),
        rssi = rssi.toInt(),
        smoothedRssi = rssi,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = mhz,
        txPower = null,
        privateAddress = kind == SignalKind.BLE,
        connected = connected
    )
}
