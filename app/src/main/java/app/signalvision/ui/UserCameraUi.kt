package app.signalvision.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.signalvision.data.CameraDraft
import app.signalvision.data.CameraKind
import app.signalvision.data.Compass
import app.signalvision.data.TagParser
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.SectionLabel
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.common.SwitchRow
import app.signalvision.ui.theme.Blackout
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
        val w = 1.5.dp.toPx()
        drawCircle(Blackout.Black.copy(alpha = 0.5f), radius = r * 0.45f, center = c, style = Stroke(w * 3))
        drawCircle(Blackout.Text, radius = r * 0.45f, center = c, style = Stroke(w))
        drawCircle(Blackout.Text, radius = 2.dp.toPx(), center = c)
        val gap = r * 0.65f
        drawLine(Blackout.Text, Offset(c.x - r, c.y), Offset(c.x - gap, c.y), w)
        drawLine(Blackout.Text, Offset(c.x + gap, c.y), Offset(c.x + r, c.y), w)
        drawLine(Blackout.Text, Offset(c.x, c.y - r), Offset(c.x, c.y - gap), w)
        drawLine(Blackout.Text, Offset(c.x, c.y + gap), Offset(c.x, c.y + r), w)
    }
}

/** Bottom panel while placing: move the map, then confirm. */
@Composable
fun PlacingPanel(moving: Boolean, onMyLocation: () -> Unit, onCancel: () -> Unit, onConfirm: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(10.dp)
            .background(Blackout.Surface, RoundedCornerShape(28.dp))
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(if (moving) "Move camera" else "Add camera", style = MaterialTheme.typography.titleLarge)
        Text("Put the crosshair on it", style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMyLocation) { Icon(Icons.Outlined.MyLocation, "Go to my location") }
            Spacer(Modifier.weight(1f))
            QuietButton("Cancel", onCancel, color = Blackout.TextDim)
            PrimaryButton(if (moving) "Put it here" else "Next", onConfirm)
        }
    }
}

private val areas = listOf("public" to "Public", "outdoor" to "Private outdoors", "indoor" to "Indoors", null to "Not sure")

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

    Sheet(
        onDismiss,
        title = if (edit.id ==
            null
        ) {
            "New camera"
        } else {
            "Edit camera"
        },
        skipPartiallyExpanded = true
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SectionLabel("Type")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CameraKind.entries.forEach { k ->
                    Pill(k.label, kind == k, dot = kindColor(k.color)) { kind = k }
                }
            }

            if (kind != CameraKind.GUARD) {
                SwitchRow(
                    label = "Facing",
                    checked = knowsDirection,
                    onChange = { knowsDirection = it },
                    detail = if (knowsDirection) "$direction° ${TagParser.compassName(direction.toDouble())}" else "Unknown",
                    modifier = Modifier.padding(top = 10.dp)
                )
                if (knowsDirection) {
                    Slider(
                        value = direction.toFloat(),
                        onValueChange = { direction = it.roundToInt() % 360 },
                        valueRange = 0f..359f,
                        colors = SliderDefaults.colors(
                            thumbColor = Blackout.Accent,
                            activeTrackColor = Blackout.Accent,
                            inactiveTrackColor = Blackout.Line
                        )
                    )
                    QuietButton(
                        heading?.let { "Use compass · ${it.roundToInt()}°" } ?: "No compass",
                        { heading?.let { direction = it.roundToInt() % 360 } },
                        enabled = heading != null
                    )
                }
            }

            SectionLabel("Watching")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                areas.forEach { (value, label) -> Pill(label, area == value) { area = value } }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                operator,
                { operator = it },
                label = { Text("Operator") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(note, {
                note = it
            }, label = { Text("Note") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())

            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "On this phone only",
                    style = MaterialTheme.typography.bodySmall,
                    color = Blackout.TextFaint,
                    modifier = Modifier.weight(1f)
                )
                QuietButton("Cancel", onDismiss, color = Blackout.TextDim)
                PrimaryButton("Save", {
                    onSave(CameraDraft(kind, direction.takeIf { knowsDirection && kind != CameraKind.GUARD }, area, operator, note))
                })
            }
        }
    }
}

/** A selectable pill, white when selected. */
@Composable
fun Pill(text: String, selected: Boolean, dot: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) Blackout.Accent else Blackout.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot != null) {
            Dot(dot, 7.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Blackout.Black else Blackout.Text)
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
