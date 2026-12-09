package app.signalvision.ui.log

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.signalvision.ar.FitProblem
import app.signalvision.log.Recording
import app.signalvision.log.SourceSummary
import app.signalvision.signals.Finder
import app.signalvision.ui.ar.dotColor
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
import kotlinx.coroutines.delay

private val RecRed = Color(0xFFFF3B3B)

/** "Hidden network" / "Unnamed device" when a signal has no name. */
internal fun logLabel(s: SourceSummary) = s.name ?: if (s.kind == "WIFI") "Hidden network" else "Unnamed device"

/** What to do so a signal can be located, in plain words. */
internal fun problemHint(p: FitProblem?): String = when (p) {
    FitProblem.TOO_FEW_READINGS -> "Only a few readings so far. Keep recording while you walk around it."
    FitProblem.AREA_TOO_SMALL -> "Walk further around it, at least 15 m, to locate it."
    FitProblem.WALK_SIDEWAYS -> "You only walked past it in a line. Walk by it from another side too."
    FitProblem.SIGNAL_TOO_FLAT -> "The signal barely changed along your walk. Get closer, or walk further."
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

/** Round red record button for the map. */
@Composable
fun RecordFab(state: Recording.State, onToggle: () -> Unit) {
    FloatingActionButton(
        onClick = onToggle,
        containerColor = if (state.active) RecRed else Neon.PanelSolid,
        contentColor = if (state.active) Color.White else RecRed,
        shape = CircleShape,
        modifier = Modifier.border(1.dp, RecRed.copy(alpha = 0.7f), CircleShape)
    ) {
        Icon(
            if (state.active) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
            if (state.active) "Stop recording" else "Record signals with your location"
        )
    }
}

/** Small "● REC" icon button for headers. */
@Composable
fun RecordIconButton(state: Recording.State, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (state.active) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
            if (state.active) "Stop recording" else "Record signals with your location",
            tint = RecRed
        )
    }
}

/** "● REC 04:12 · 1,234 READINGS · 56 SIGNALS", shown while recording. */
@Composable
fun RecordingBanner(state: Recording.State, modifier: Modifier = Modifier) {
    if (!state.active) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.active) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val secs = ((now - state.startedAtMs) / 1000).coerceAtLeast(0)
    val time = "%02d:%02d".format(secs / 60, secs % 60)
    Row(
        modifier
            .background(Neon.Panel, RoundedCornerShape(50))
            .border(1.dp, RecRed.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(RecRed))
        Spacer(Modifier.width(8.dp))
        Text(
            if (state.gpsReady || state.samples > 0) {
                "REC $time · %,d READINGS · %,d SIGNALS".format(state.samples, state.signals)
            } else {
                "REC $time · WAITING FOR GPS"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (state.gpsReady || state.samples > 0) Neon.Yellow else Neon.TextDim
        )
    }
}

/** Every logged signal, with the "estimated sources" layer switch and a delete-everything button. */
@OptIn(ExperimentalMaterial3Api::class)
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Neon.PanelSolid) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("SIGNAL LOG", style = HudTitle, color = Neon.Cyan)
            Text(
                "%,d readings of %,d signals, saved on this phone only.".format(totalSamples, summaries.size),
                style = MaterialTheme.typography.bodySmall,
                color = Neon.TextDim
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show estimated locations", style = MaterialTheme.typography.bodyMedium)
                    Text("A pin for every signal with enough readings", style = MaterialTheme.typography.bodySmall, color = Neon.TextDim)
                }
                Switch(
                    checked = showAll,
                    onCheckedChange = onShowAll,
                    colors = SwitchDefaults.colors(checkedTrackColor = Neon.Magenta, checkedThumbColor = Color.White)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (summaries.isEmpty()) {
            Text(
                "Nothing recorded yet. Tap the red record button and walk around: Signal Vision logs the Wi-Fi " +
                    "networks and Bluetooth devices it hears, with your GPS position, so it can map them.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(summaries, key = { it.id }) { s -> LogRow(s) { onPick(s) } }
            }
            TextButton(onClick = { confirm = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Filled.DeleteOutline, null, tint = Neon.Magenta)
                Spacer(Modifier.width(6.dp))
                Text("Delete the whole log", color = Neon.Magenta)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Neon.PanelSolid,
            title = { Text("Delete the signal log?") },
            text = { Text("All recorded readings and locations will be erased from this phone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onDeleteAll()
                }) { Text("Delete", color = Neon.Magenta) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun LogRow(s: SourceSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (s.kind == "WIFI") Icons.Filled.Wifi else Icons.Filled.Bluetooth,
            null,
            tint = dotColor(Finder.strength(s.maxRssi.toFloat())),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    logLabel(s),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (s.suspicion > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text("CAMERA?", style = MaterialTheme.typography.labelSmall, color = Neon.Magenta)
                }
            }
            Text(
                listOfNotNull(s.vendor, "%,d readings".format(s.samples)).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Neon.TextDim
            )
        }
        Text("${s.maxRssi} dBm", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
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
    val accent = if (s.suspicion > 0) Neon.Magenta else Neon.Cyan
    Column(
        modifier
            .fillMaxWidth()
            .padding(10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Neon.Panel)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(
                    if (s.kind ==
                        "WIFI"
                    ) {
                        "WI-FI"
                    } else {
                        "BLUETOOTH"
                    },
                    s.vendor?.uppercase(),
                    if (s.suspicion > 0) "CAMERA?" else null
                )
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = Neon.TextDim) }
        }
        Text(
            logLabel(s),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(end = 12.dp)
        )
        Spacer(Modifier.height(8.dp))
        Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (e.lat != null) {
                Text(
                    "Probably within about ${e.uncertaintyM?.let { maxOf(it, 5f).toInt() } ?: "?"} m of the pin " +
                        "(readings fit within ${"%.0f".format(e.fitErrorDb ?: 0f)} dB).",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text("Rough area only (dashed circle). ${problemHint(e.problem)}", style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "%,d readings · strongest %d dBm · %,d spots on the map".format(s.samples, e.strongestRssi, e.cells.size),
                style = MaterialTheme.typography.bodySmall,
                color = Neon.TextDim
            )
            Text(
                "Coloured spots show where you measured it: pale weak, yellow strong. GPS is only accurate to a " +
                    "few metres, so treat the pin as a place to look, not an exact spot.",
                style = MaterialTheme.typography.bodySmall,
                color = Neon.TextDim
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 12.dp)) {
            if (onDirections != null) {
                OutlinedButton(onClick = onDirections) {
                    Icon(Icons.Filled.Directions, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Directions")
                }
            }
            if (onMarkCamera != null) {
                OutlinedButton(onClick = onMarkCamera) { Text("It's a camera") }
            }
            TextButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, null, Modifier.size(18.dp), tint = Neon.Magenta)
                Spacer(Modifier.width(6.dp))
                Text("Delete", color = Neon.Magenta)
            }
        }
    }
}
