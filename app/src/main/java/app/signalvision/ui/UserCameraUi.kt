package app.signalvision.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.signalvision.data.CameraDraft
import app.signalvision.data.CameraKind
import app.signalvision.data.Compass
import app.signalvision.data.TagParser
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
import java.io.File
import kotlin.math.roundToInt

/** Where a camera is being added or edited: its id (null for a new one), position and details. */
data class CameraEdit(val id: String?, val lat: Double, val lon: Double, val draft: CameraDraft)

/** Crosshair in the middle of the map while placing a camera. */
@Composable
fun Crosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.size(56.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2
        drawCircle(Neon.Magenta, radius = r * 0.45f, center = c, style = Stroke(2.dp.toPx()))
        drawCircle(Neon.Magenta, radius = 2.5.dp.toPx(), center = c)
        val gap = r * 0.6f
        drawLine(Neon.Magenta, Offset(c.x - r, c.y), Offset(c.x - gap, c.y), 2.dp.toPx())
        drawLine(Neon.Magenta, Offset(c.x + gap, c.y), Offset(c.x + r, c.y), 2.dp.toPx())
        drawLine(Neon.Magenta, Offset(c.x, c.y - r), Offset(c.x, c.y - gap), 2.dp.toPx())
        drawLine(Neon.Magenta, Offset(c.x, c.y + gap), Offset(c.x, c.y + r), 2.dp.toPx())
    }
}

/** Bottom panel while placing: move the map, then confirm. */
@Composable
fun PlacingPanel(moving: Boolean, onMyLocation: () -> Unit, onCancel: () -> Unit, onConfirm: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(10.dp)
            .background(Neon.Panel, RoundedCornerShape(18.dp))
            .border(1.dp, Neon.Magenta.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(if (moving) "MOVE CAMERA" else "ADD A CAMERA", style = HudTitle, color = Neon.Magenta)
        Text("Move the map so the crosshair sits on the camera, zoomed in as far as you can.", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onMyLocation) {
                Icon(Icons.Filled.MyLocation, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Me")
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = Neon.Magenta, contentColor = Neon.Ink)) {
                Text(if (moving) "Put it here" else "Next")
            }
        }
    }
}

private val areas = listOf("public" to "Public space", "outdoor" to "Private, outdoors", "indoor" to "Indoors", null to "Not sure")

/** The details form for a camera you're adding or editing. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CameraEditorSheet(edit: CameraEdit, onSave: (CameraDraft) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(edit.draft.kind) }
    var knowsDirection by rememberSaveable { mutableStateOf(edit.draft.directionDeg != null) }
    var direction by rememberSaveable { mutableIntStateOf(edit.draft.directionDeg ?: 0) }
    var area by rememberSaveable { mutableStateOf(edit.draft.area) }
    var operator by rememberSaveable { mutableStateOf(edit.draft.operator.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(edit.draft.note.orEmpty()) }
    val heading by remember { Compass.headings(context, edit.lat, edit.lon) }.collectAsState(initial = null)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Neon.PanelSolid,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(if (edit.id == null) "NEW CAMERA" else "EDIT CAMERA", style = HudTitle, color = Neon.Magenta)
            Text("Saved on this phone only.", style = MaterialTheme.typography.bodySmall, color = Neon.TextDim)

            Text("TYPE", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CameraKind.entries.forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text(k.label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = kindColor(k.color).copy(alpha = 0.25f))
                    )
                }
            }

            if (kind != CameraKind.GUARD) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("FACING", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan, modifier = Modifier.weight(1f))
                    Text(if (knowsDirection) "Known" else "Unknown", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = knowsDirection,
                        onCheckedChange = { knowsDirection = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Neon.Magenta)
                    )
                }
                if (knowsDirection) {
                    Text("$direction° ${TagParser.compassName(direction.toDouble())}", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = direction.toFloat(),
                        onValueChange = { direction = it.roundToInt() % 360 },
                        valueRange = 0f..359f,
                        colors = SliderDefaults.colors(thumbColor = Neon.Magenta, activeTrackColor = Neon.Magenta)
                    )
                    OutlinedButton(onClick = { heading?.let { direction = it.roundToInt() % 360 } }, enabled = heading != null) {
                        Icon(Icons.Filled.Explore, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(heading?.let { "Use phone compass (${it.roundToInt()}°)" } ?: "No compass on this phone")
                    }
                    Text(
                        "Tip: stand under the camera, point the back of the phone where it looks, and tap the compass button.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Neon.TextDim
                    )
                }
            }

            Text("WATCHING", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                areas.forEach { (value, label) ->
                    FilterChip(selected = area == value, onClick = { area = value }, label = { Text(label) })
                }
            }

            OutlinedTextField(operator, {
                operator = it
            }, label = { Text("Operator (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())

            Spacer(Modifier.height(4.dp))
            Row {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    onClick = {
                        onSave(CameraDraft(kind, direction.takeIf { knowsDirection && kind != CameraKind.GUARD }, area, operator, note))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Neon.Magenta, contentColor = Neon.Ink)
                ) { Text("Save") }
            }
        }
    }
}

/** Shares the GeoJSON text of your cameras through the share sheet (another app, a file, email…). */
fun shareGeoJson(context: Context, geoJson: String) {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, "my-cameras.geojson").apply { writeText(geoJson) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/geo+json")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "My cameras (Signal Vision)")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivitySafely(Intent.createChooser(send, "Export your cameras"))
}
