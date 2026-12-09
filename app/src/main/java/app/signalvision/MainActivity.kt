package app.signalvision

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.signalvision.ui.signals.SignalsScreen
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.theme.Neon
import app.signalvision.ui.theme.SignalVisionTheme

class MainActivity : ComponentActivity() {
    private val mapVm: MapViewModel by viewModels()
    private val detectVm: DetectViewModel by viewModels()
    private val signalsVm: SignalsViewModel by viewModels()
    private val logVm: SignalLogViewModel by viewModels()
    private val extrasVm: ExtrasViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            SignalVisionTheme {
                var tab by rememberSaveable { mutableStateOf(Tab.SIGNALS) }
                var showAbout by rememberSaveable { mutableStateOf(false) }
                // Back from another tab returns home first; screens' own back handlers (e.g. closing the finder) win.
                BackHandler(enabled = tab != Tab.SIGNALS) { tab = Tab.SIGNALS }

                Column(Modifier.fillMaxSize().background(Neon.Ink)) {
                    // The tab bar handles the navigation-bar inset, so screens above it don't pad for it again.
                    Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
                        when (tab) {
                            Tab.SIGNALS -> SignalsScreen(signalsVm, onAbout = { showAbout = true })
                            Tab.AR -> ArScreen(signalsVm, mapVm, logVm)
                            Tab.MAP -> MapScreen(mapVm, logVm, onAbout = { showAbout = true })
                            Tab.OPTICAL -> DetectScreen(detectVm)
                            Tab.EXTRAS -> ExtrasScreen(extrasVm)
                        }
                    }
                    NavBar(tab) { tab = it }
                }
                if (showAbout) AboutDialog(onDismiss = { showAbout = false })
            }
        }
    }
}
