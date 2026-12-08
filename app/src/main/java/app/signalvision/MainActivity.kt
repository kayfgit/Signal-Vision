package app.signalvision

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.signalvision.ui.MapScreen
import app.signalvision.ui.MapViewModel
import app.signalvision.ui.detect.DetectScreen
import app.signalvision.ui.detect.DetectViewModel
import app.signalvision.ui.signals.SignalsScreen
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.theme.SignalVisionTheme

class MainActivity : ComponentActivity() {
    private val vm: MapViewModel by viewModels()
    private val detectVm: DetectViewModel by viewModels()
    private val signalsVm: SignalsViewModel by viewModels()

    private enum class Screen { MAP, DETECT, SIGNALS }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            SignalVisionTheme {
                var screen by rememberSaveable { mutableStateOf(Screen.MAP) }
                when (screen) {
                    Screen.MAP -> MapScreen(vm, onOpenDetector = { screen = Screen.DETECT }, onOpenSignals = { screen = Screen.SIGNALS })
                    Screen.DETECT -> DetectScreen(detectVm, onBack = { screen = Screen.MAP })
                    Screen.SIGNALS -> SignalsScreen(signalsVm, onBack = { screen = Screen.MAP })
                }
            }
        }
    }
}
