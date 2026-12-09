package app.signalvision.ui.ar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.signalvision.ui.signals.SignalsViewModel

@Composable
fun ArScreen(signals: SignalsViewModel) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("AR view") }
}
