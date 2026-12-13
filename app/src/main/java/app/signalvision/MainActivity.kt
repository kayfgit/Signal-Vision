package app.signalvision

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.signalvision.log.TrackerAlerts
import app.signalvision.ui.AboutDialog
import app.signalvision.ui.MapScreen
import app.signalvision.ui.MapViewModel
import app.signalvision.ui.NavBar
import app.signalvision.ui.Tab
import app.signalvision.ui.ar.ArScreen
import app.signalvision.ui.detect.DetectScreen
import app.signalvision.ui.detect.DetectViewModel
import app.signalvision.ui.extras.ExtrasScreen
import app.signalvision.ui.extras.ExtrasViewModel
import app.signalvision.ui.log.SignalLogViewModel
import app.signalvision.ui.roomcheck.RoomCheckScreen
import app.signalvision.ui.roomcheck.RoomCheckViewModel
import app.signalvision.ui.signals.SignalsScreen
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.SignalVisionTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val mapVm: MapViewModel by viewModels()
    private val detectVm: DetectViewModel by viewModels()
    private val signalsVm: SignalsViewModel by viewModels()
    private val logVm: SignalLogViewModel by viewModels()
    private val extrasVm: ExtrasViewModel by viewModels()
    private val roomVm: RoomCheckViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) locate(intent)
        setContent {
            SignalVisionTheme {
                var tab by rememberSaveable { mutableStateOf(Tab.SIGNALS) }
                var roomCheck by rememberSaveable { mutableStateOf(false) }
                // A tracker alert was tapped: open its finder.
                val locating by locateRequests.collectAsState()
                LaunchedEffect(locating) {
                    locating?.let {
                        roomCheck = false
                        tab = Tab.SIGNALS
                        signalsVm.select(it)
                        locateRequests.value = null
                    }
                }
                var showAbout by rememberSaveable { mutableStateOf(false) }
                // Back from another tab returns home first; screens' own back handlers (e.g. closing the finder) win.
                BackHandler(enabled = tab != Tab.SIGNALS && !roomCheck) { tab = Tab.SIGNALS }

                if (roomCheck) {
                    // Full screen, over the tabs: a focused walk-through.
                    RoomCheckScreen(
                        roomVm,
                        detectVm,
                        onClose = { roomCheck = false },
                        onOpenSignal = { id ->
                            roomCheck = false
                            tab = Tab.SIGNALS
                            signalsVm.select(id)
                        }
                    )
                } else {
                    Column(Modifier.fillMaxSize().background(Blackout.Black)) {
                        // The tab bar handles the navigation-bar inset, so screens above it don't pad for it again.
                        Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
                            when (tab) {
                                Tab.SIGNALS -> SignalsScreen(
                                    signalsVm,
                                    onAbout = { showAbout = true },
                                    onRoomCheck = {
                                        roomVm.open()
                                        roomCheck = true
                                    }
                                )

                                Tab.AR -> ArScreen(signalsVm, mapVm, logVm)

                                Tab.MAP -> MapScreen(mapVm, logVm)

                                Tab.OPTICAL -> DetectScreen(detectVm)

                                Tab.EXTRAS -> ExtrasScreen(extrasVm)
                            }
                        }
                        NavBar(tab) { tab = it }
                    }
                }
                if (showAbout) AboutDialog(onDismiss = { showAbout = false })
            }
        }
    }

    private val locateRequests = MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        locate(intent)
    }

    private fun locate(intent: Intent?) {
        if (intent?.action == TrackerAlerts.ACTION_LOCATE) intent.getStringExtra(TrackerAlerts.EXTRA_ID)?.let { locateRequests.value = it }
    }
}
