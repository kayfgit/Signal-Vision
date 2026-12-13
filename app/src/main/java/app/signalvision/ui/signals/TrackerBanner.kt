package app.signalvision.ui.signals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.signalvision.signals.TrackerAlert
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.theme.Blackout

/** "AirTag may be following you", with Find it (opens the finder) and It's mine (stops the alerts). */
@Composable
internal fun TrackerBanner(alert: TrackerAlert, modifier: Modifier = Modifier, onFind: () -> Unit, onMine: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(Blackout.Surface, shape)
            .border(1.dp, Blackout.Red.copy(alpha = 0.5f), shape)
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(Blackout.Red)
            Spacer(Modifier.width(10.dp))
            Text("${alert.label} may be following you", style = MaterialTheme.typography.titleSmall)
        }
        Text(
            "Heard near you ${alert.summary}. If it isn't yours, find it and check your bag, coat and car.",
            style = MaterialTheme.typography.bodySmall,
            color = Blackout.TextDim,
            modifier = Modifier.padding(top = 4.dp, end = 8.dp)
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuietButton("It's mine", onMine, color = Blackout.TextDim)
            PrimaryButton("Find it", onFind, color = Blackout.Red)
        }
    }
}
