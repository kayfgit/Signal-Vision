package app.signalvision.ui.signals

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.log.GuardProblem
import app.signalvision.log.GuardStatus
import app.signalvision.log.TrackerGuard
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.Notice
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.common.SwitchRow
import app.signalvision.ui.startActivitySafely
import app.signalvision.ui.theme.Blackout

/** Turns Tracker Guard on and off, says how it's doing, and walks you through what it needs. */
@Composable
fun TrackerGuardSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val status by TrackerGuard.status.collectAsStateWithLifecycle()
    var problem by remember { mutableStateOf<GuardProblem?>(null) }
    var notificationsOff by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun refresh() {
        TrackerGuard.load(context)
        problem = TrackerGuard.problem(context)
        notificationsOff = !NotificationManagerCompat.from(context).areNotificationsEnabled()
        now = System.currentTimeMillis()
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }

    // Each permission is asked at most once per walk-through; after a "no", the button opens the app's settings.
    val asked = remember { HashSet<String>() }
    fun appSettings() = context.startActivitySafely(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
    )
    lateinit var next: () -> Unit
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { next() }
    val backgroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { next() }
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { next() }
    next = {
        refresh()
        val background = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val notify = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted(Manifest.permission.POST_NOTIFICATIONS)
        when {
            problem == GuardProblem.NO_LOCATION_PERMISSION || problem == GuardProblem.NO_BLUETOOTH_PERMISSION ->
                if (asked.add("scan")) scanLauncher.launch(scanPermissions)

            // Android 11+ shows its settings page for this one: "Allow all the time".
            background -> if (asked.add("background")) backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

            notify -> if (asked.add("notify")) notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)

            else -> if (status.enabled) TrackerGuard.checkNow(context)
        }
    }

    Sheet(onDismiss, title = "Tracker Guard", skipPartiallyExpanded = true) {
        TrackerGuardContent(
            status = status,
            problem = problem,
            notificationsOff = notificationsOff,
            nowWallMs = now,
            onToggle = { on ->
                TrackerGuard.setEnabled(context, on)
                if (on) {
                    asked.clear()
                    next()
                }
            },
            onFix = { p ->
                when (p) {
                    GuardProblem.NO_LOCATION_PERMISSION, GuardProblem.NO_BLUETOOTH_PERMISSION ->
                        if (asked.add("scan")) scanLauncher.launch(scanPermissions) else appSettings()

                    // Only reported on Android 10+, where "Allow all the time" exists.
                    GuardProblem.NO_BACKGROUND_LOCATION -> {
                        val first = asked.add("background")
                        if (first && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            appSettings()
                        }
                    }

                    GuardProblem.BLUETOOTH_OFF -> context.startActivitySafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

                    GuardProblem.LOCATION_OFF -> context.startActivitySafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

                    GuardProblem.NO_FIX, GuardProblem.NO_BLUETOOTH -> Unit
                }
            },
            onNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && asked.add("notify")) {
                    notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivitySafely(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }
            },
            onBattery = { context.startActivitySafely(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
            onCheckNow = { TrackerGuard.checkNow(context) }
        )
    }
}

/** The sheet's content, without Android calls (for screenshots). [problem] is what stops checks right now. */
@Composable
internal fun TrackerGuardContent(
    status: GuardStatus,
    problem: GuardProblem?,
    notificationsOff: Boolean,
    nowWallMs: Long,
    onToggle: (Boolean) -> Unit,
    onFix: (GuardProblem) -> Unit,
    onNotifications: () -> Unit,
    onBattery: () -> Unit,
    onCheckNow: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text(
            "Warns you when an AirTag, SmartTag, Tile or other tracker keeps turning up in different places you go, " +
                "even when the app is closed.",
            style = MaterialTheme.typography.bodyMedium,
            color = Blackout.TextDim
        )
        SwitchRow(
            "Watch in the background",
            status.enabled,
            onToggle,
            Modifier.padding(top = 12.dp),
            detail = "A short check about every 15 minutes"
        )
        if (status.enabled) {
            val shown = problem ?: status.problem?.takeIf { it == GuardProblem.NO_FIX }
            if (shown != null) {
                Notice(shown.text, Modifier.padding(top = 8.dp), action = shown.action) { onFix(shown) }
            }
            if (notificationsOff) {
                Notice(
                    "Notifications are off: alerts only show in the app",
                    Modifier.padding(top = 8.dp),
                    action = "Allow",
                    onAction = onNotifications
                )
            }
            if (status.overdue(nowWallMs)) {
                Notice(
                    "No check for over 3 hours. Battery saving may be stopping it",
                    Modifier.padding(top = 8.dp),
                    action = "Settings",
                    onAction = onBattery
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(if (problem == null) Blackout.Green else Blackout.Amber, 8.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    if (problem == null) status.summary(nowWallMs) else "Paused until that's fixed",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                QuietButton("Check now", onCheckNow, enabled = problem == null)
            }
        }
        Text(
            "Each check listens for trackers for 10 seconds and takes one location fix. An alert needs the same tracker " +
                "in 3 places at least 250 m apart over 10 minutes or more. Places stay on this phone and are forgotten " +
                "after 4 hours.",
            style = MaterialTheme.typography.bodySmall,
            color = Blackout.TextDim,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            "Android may wait longer between checks when the phone is idle. Trackers that change their address often, " +
                "like Samsung SmartTags, can be missed.",
            style = MaterialTheme.typography.bodySmall,
            color = Blackout.TextFaint,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}
