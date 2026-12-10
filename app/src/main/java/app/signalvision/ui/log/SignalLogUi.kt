package app.signalvision.ui.log

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.signalvision.ar.FitProblem
import app.signalvision.log.Recording
import app.signalvision.log.SourceSummary
import app.signalvision.ui.MapCard
import app.signalvision.ui.MapCardTitle
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.common.SwitchRow
import app.signalvision.ui.common.glass
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric
import kotlinx.coroutines.delay

private val RecRed = Blackout.Red

/** "Hidden network" / "Unnamed device" when a signal has no name. */
internal fun logLabel(s: SourceSummary) = s.name ?: if (s.kind == "WIFI") "Hidden network" else "Unnamed device"

/** What to do so a signal can be located, in plain words. */
internal fun problemHint(p: FitProblem?): String = when (p) {
    FitProblem.TOO_FEW_READINGS -> "Keep walking around it"
    FitProblem.AREA_TOO_SMALL -> "Walk at least 15 m around it"
    FitProblem.WALK_SIDEWAYS -> "Pass it from another side too"
    FitProblem.SIGNAL_TOO_FLAT -> "Get closer, or walk further"
    null -> ""
}

/**
 * Starts or stops recording, asking first for what's missing: location (required), Bluetooth scan and
 * notifications (optional: recording still works without them).
 */
@Composable
fun rememberRecordToggle(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (has(context, Manifest.permission.ACCESS_FINE_LOCATION)) Recording.start(context)
    }
    return remember(context) {
        {
            if (Recording.state.value.active) {
                Recording.stop(context)
            } else {
                val wanted = buildList {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_SCAN)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                }.filterNot { has(context, it) }
                if (wanted.isEmpty()) Recording.start(context) else launcher.launch(wanted.toTypedArray())
            }
        }
    }
}

private fun has(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

/** Round record button for the map: a red dot on glass, filled red while recording. */
@Composable
fun RecordFab(state: Recording.State, onToggle: () -> Unit) {
    Box(
        Modifier
            .size(46.dp)
            .then(if (state.active) Modifier.clip(CircleShape).background(RecRed) else Modifier.glass(CircleShape))
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (state.active) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
            if (state.active) "Stop recording" else "Record signals with your location",
            tint = if (state.active) Color.White else RecRed,
            modifier = Modifier.size(if (state.active) 20.dp else 18.dp)
        )
    }
}

/** Small record icon button for headers. */
@Composable
fun RecordIconButton(state: Recording.State, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (state.active) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
            if (state.active) "Stop recording" else "Record signals with your location",
            tint = RecRed,
            modifier = Modifier.size(if (state.active) 22.dp else 16.dp)
        )
    }
}

/** "● 04:12 · 56 signals", shown while recording. */
@Composable
fun RecordingBanner(state: Recording.State, modifier: Modifier = Modifier, clock: () -> Long = System::currentTimeMillis) {
    if (!state.active) return
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(state.active) {
        while (true) {
            now = clock()
            delay(1_000)
        }
    }
    val secs = ((now - state.startedAtMs) / 1000).coerceAtLeast(0)
    val time = "%02d:%02d".format(secs / 60, secs % 60)
    val ready = state.gpsReady || state.samples > 0
    Row(
        modifier.glass().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(RecRed, 7.dp)
        Spacer(Modifier.width(8.dp))
        Text(time, style = MaterialTheme.typography.labelLarge.merge(Numeric))
        Text(
            if (ready) "  ·  %,d signals".format(state.signals) else "  ·  waiting for GPS",
            style = MaterialTheme.typography.labelLarge.merge(Numeric),
            color = Blackout.TextDim
        )
    }
}

/** Every logged signal, with the "estimated sources" layer switch and a delete-everything button. */
@Composable
fun SignalLogSheet(
    summaries: List<SourceSummary>,
    totalSamples: Int,
    showAll: Boolean,
    onShowAll: (Boolean) -> Unit,
    onPick: (SourceSummary) -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirm by remember { mutableStateOf(false) }
    Sheet(onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("Signal log", style = MaterialTheme.typography.titleLarge)
            Text(
                "%,d signals · %,d readings".format(summaries.size, totalSamples),
                style = MaterialTheme.typography.bodySmall.merge(Numeric),
                color = Blackout.TextDim
            )
            if (summaries.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                SwitchRow("Show all on map", showAll, onShowAll)
            }
        }
        if (summaries.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Nothing recorded yet", style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim)
                Text("Tap record and walk around", style = MaterialTheme.typography.bodySmall, color = Blackout.TextFaint)
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(summaries, key = { it.id }) { s -> LogRow(s) { onPick(s) } }
            }
            QuietButton("Delete all", { confirm = true }, Modifier.padding(start = 12.dp, top = 4.dp), color = Blackout.Red)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Blackout.Surface,
            title = { Text("Delete the log?") },
            text = { Text("All readings are erased from this phone.", color = Blackout.TextDim) },
            confirmButton = {
                QuietButton("Delete", {
                    confirm = false
                    onDeleteAll()
                }, color = Blackout.Red)
            },
            dismissButton = { QuietButton("Cancel", { confirm = false }) }
        )
    }
}

@Composable
private fun LogRow(s: SourceSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (s.kind == "WIFI") Icons.Filled.Wifi else Icons.Filled.Bluetooth,
            null,
            tint = if (s.suspicion > 0) Blackout.Red else Blackout.TextDim,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(logLabel(s), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (s.suspicion > 0) "Camera-like" else s.vendor ?: "%,d readings".format(s.samples),
                style = MaterialTheme.typography.bodySmall,
                color = if (s.suspicion > 0) Blackout.Red else Blackout.TextDim,
                maxLines = 1
            )
        }
        Text("${s.maxRssi}", style = MaterialTheme.typography.bodySmall.merge(Numeric), color = Blackout.TextDim)
    }
}

/** The selected logged signal: where it probably is, and how sure that is. */
@Composable
fun SignalLogCard(
    item: EstimatedSource,
    onClose: () -> Unit,
    onDirections: (() -> Unit)?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onMarkCamera: (() -> Unit)? = null
) {
    val s = item.summary
    val e = item.estimate
    MapCard(modifier) {
        MapCardTitle(
            kicker = listOfNotNull(if (s.kind == "WIFI") "Wi-Fi" else "Bluetooth", s.vendor, if (s.suspicion > 0) "camera-like" else null)
                .joinToString(" · "),
            title = logLabel(s),
            onClose = onClose,
            kickerColor = if (s.suspicion > 0) Blackout.Red else Blackout.TextDim
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (e.lat != null) {
                "Within ~${e.uncertaintyM?.let { maxOf(it, 5f).toInt() } ?: "?"} m of the pin"
            } else {
                "Rough area · ${problemHint(e.problem)}"
            },
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            "%,d readings · peak %d dBm".format(s.samples, e.strongestRssi),
            style = MaterialTheme.typography.bodySmall.merge(Numeric),
            color = Blackout.TextDim
        )
        Row(
            Modifier.padding(top = 16.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onDirections != null) PrimaryButton("Directions", onDirections)
            if (onMarkCamera != null) QuietButton("It's a camera", onMarkCamera)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, "Delete", tint = Blackout.TextDim) }
        }
    }
}
