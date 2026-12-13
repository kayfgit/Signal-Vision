package app.signalvision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.signalvision.log.GuardProblem
import app.signalvision.log.GuardStatus
import app.signalvision.ui.signals.TrackerGuardContent
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.SignalVisionTheme
import org.junit.Rule
import org.junit.Test

/** Tracker Guard's sheet. Record with `./gradlew :app:recordPaparazziDebug --tests '*TrackerGuardScreenshotTest*'`. */
class TrackerGuardScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    private val now = 1_765_000_000_000L

    @Test
    fun off() = sheet(GuardStatus(), problem = null, notificationsOff = false)

    @Test
    fun onAndWatching() = sheet(GuardStatus(true, now - 6 * 60_000L, trackersHeard = 1), problem = null, notificationsOff = false)

    @Test
    fun needsBackgroundLocation() = sheet(GuardStatus(true), GuardProblem.NO_BACKGROUND_LOCATION, notificationsOff = true)

    private fun sheet(status: GuardStatus, problem: GuardProblem?, notificationsOff: Boolean) = paparazzi.snapshot {
        SignalVisionTheme {
            Box(Modifier.fillMaxSize().background(Blackout.Black)) {
                // Stands in for the bottom sheet.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Blackout.Surface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .padding(top = 24.dp, bottom = 32.dp)
                ) {
                    Title()
                    TrackerGuardContent(status, problem, notificationsOff, now, {}, {}, {}, {}, {})
                }
            }
        }
    }

    @Composable
    private fun Title() = Text(
        "Tracker Guard",
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
    )
}
