package app.signalvision.ui

import android.location.Location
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.signalvision.data.Camera
import app.signalvision.data.CameraKind
import app.signalvision.data.Geo
import app.signalvision.data.Sector
import app.signalvision.data.TagParser
import app.signalvision.ui.theme.Neon
import kotlin.math.roundToInt

// ---------------------------------------------------------------- detail card

@Composable
fun CameraDetailCard(
    camera: Camera,
    userLocation: Location?,
    onClose: () -> Unit,
    onOpenOsm: () -> Unit,
    onDirections: () -> Unit,
    modifier: Modifier = Modifier,
    userActions: UserCameraActions? = null
) {
    var showTags by remember(camera.id) { mutableStateOf(false) }
    var confirmDelete by remember(camera.id) { mutableStateOf(false) }
    val accent = kindColor(camera.kind.color)
    Column(
        modifier
            .fillMaxWidth()
            .padding(10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Neon.Panel)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(
                camera.kind.label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = Neon.TextDim) }
        }
        Text(
            camera.name ?: camera.operator ?: "Unnamed ${if (camera.kind == CameraKind.GUARD) "post" else "camera"}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(end = 12.dp)
        )
        Spacer(Modifier.height(10.dp))

        Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (userLocation != null) {
                val d = Geo.distance(userLocation.latitude, userLocation.longitude, camera.lat, camera.lon)
                val b = Geo.bearing(userLocation.latitude, userLocation.longitude, camera.lat, camera.lon)
                InfoRow("Distance", "${Geo.formatDistance(d)} ${TagParser.compassName(b)} of you")
            }
            InfoRow("Facing", facingText(camera))
            camera.area?.let { InfoRow("Watching", areaText(it)) }
            camera.zone?.let { InfoRow("Zone", it.replace('_', ' ')) }
            camera.mount?.let { InfoRow("Mount", it.replace('_', ' ')) }
            camera.operator?.takeIf { it != camera.name }?.let { InfoRow("Operator", it) }
            camera.manufacturer?.let { InfoRow("Maker", it) }
            camera.tags["note"]?.takeIf { camera.isUserAdded }?.let { InfoRow("Note", it) }
            camera.lastChecked?.let { InfoRow(if (camera.isUserAdded) "Saved" else "Last checked", it) }
            InfoRow("Source", if (camera.isUserAdded) "Added by you · on this phone only" else "OSM ${camera.osmType} ${camera.osmId}")
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 12.dp)) {
            OutlinedButton(onClick = onDirections) {
                Icon(Icons.Filled.Directions, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Directions")
            }
            if (userActions == null) {
                OutlinedButton(onClick = onOpenOsm) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("OSM")
                }
            } else {
                OutlinedButton(onClick = userActions.onEdit) { Text("Edit") }
                OutlinedButton(onClick = userActions.onMove) { Text("Move") }
            }
            TextButton(onClick = { showTags = !showTags }) { Text(if (showTags) "Hide tags" else "Tags") }
        }
        if (userActions != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 12.dp)) {
                TextButton(onClick = userActions.onAddToOsm) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add to OpenStreetMap")
                }
                Spacer(Modifier.weight(1f))
                if (confirmDelete) {
                    TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
                    TextButton(onClick = userActions.onDelete) { Text("Delete it", color = Neon.Magenta) }
                } else {
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Neon.Magenta) }
                }
            }
            if (confirmDelete) {
                Text(
                    "Delete this camera from your phone? This can't be undone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neon.TextDim
                )
            }
        }
        if (showTags) {
            Spacer(Modifier.height(6.dp))
            SelectionContainer {
                Column(Modifier.padding(end = 12.dp)) {
                    camera.tags.toSortedMap().forEach { (k, v) ->
                        Text(
                            "$k = $v",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = Neon.TextDim
                        )
                    }
                }
            }
        }
    }
}

/** What you can do with a camera you added yourself. */
class UserCameraActions(val onEdit: () -> Unit, val onMove: () -> Unit, val onDelete: () -> Unit, val onAddToOsm: () -> Unit)

@Composable
private fun InfoRow(label: String, value: String) {
    Row {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = Neon.TextDim,
            modifier = Modifier.width(104.dp).padding(top = 2.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun facingText(c: Camera): String {
    if (c.kind == CameraKind.GUARD) return "n/a"
    if (c.directions.isEmpty()) return "Unknown (not mapped)"
    return c.directions.joinToString("; ") { sectorText(it) }
}

private fun sectorText(s: Sector): String {
    if (s.width >= 360.0) return "All around (panning)"
    return "${TagParser.compassName(s.center)} · ${s.center.roundToInt()}°"
}

private fun areaText(v: String) = when (v) {
    "public" -> "Public space"
    "outdoor" -> "Private outdoor area"
    "indoor" -> "Indoor"
    else -> v
}

// ---------------------------------------------------------------- nearby list

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbySheet(items: List<MapViewModel.Nearby>, fromUser: Boolean, onPick: (Camera) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Neon.PanelSolid
    ) {
        Text(
            if (fromUser) "NEAREST TO YOU" else "NEAREST TO MAP CENTER",
            style = MaterialTheme.typography.labelMedium,
            color = Neon.Cyan,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        if (items.isEmpty()) {
            Text(
                "No cameras loaded yet. Zoom in on an area to scan it.",
                color = Neon.TextDim,
                modifier = Modifier.padding(20.dp)
            )
        }
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(items, key = { it.camera.id }) { n ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(n.camera) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(kindColor(n.camera.kind.color)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.camera.kind.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        val sub = listOfNotNull(n.camera.name ?: n.camera.operator, n.camera.area?.let(::areaText))
                        if (sub.isNotEmpty()) {
                            Text(
                                sub.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = Neon.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Geo.formatDistance(n.distanceM), style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
                        Text(TagParser.compassName(n.bearing), style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
                    }
                }
                HorizontalDivider(color = Neon.Line.copy(alpha = 0.12f), modifier = Modifier.padding(start = 44.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- layers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayersSheet(
    settings: MapSettings,
    counts: Map<CameraKind, Int>,
    onToggleKind: (CameraKind) -> Unit,
    onCones: (Boolean) -> Unit,
    onStyle: (MapStyle) -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
    userCameraCount: Int = 0,
    onExportUserCameras: () -> Unit = {}
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Neon.PanelSolid) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            SectionTitle("MAPPED CAMERAS · OPENSTREETMAP")
            CameraKind.entries.forEach { kind ->
                SwitchRow(
                    dotColor = kindColor(kind.color),
                    label = kind.label,
                    trailing = counts[kind]?.let { "$it in view" },
                    checked = kind in settings.enabledKinds,
                    onChange = { onToggleKind(kind) }
                )
            }
            SwitchRow(
                dotColor = null,
                label = "View cones (zoom in to see)",
                trailing = null,
                checked = settings.showCones,
                onChange = onCones
            )

            Spacer(Modifier.height(18.dp))
            SectionTitle("MAP STYLE")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                MapStyle.entries.forEachIndexed { i, style ->
                    SegmentedButton(
                        selected = settings.style == style,
                        onClick = { onStyle(style) },
                        shape = SegmentedButtonDefaults.itemShape(i, MapStyle.entries.size)
                    ) { Text(style.label) }
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("YOUR CAMERAS")
            Text(
                if (userCameraCount == 0) {
                    "Tap + on the map to mark a camera you've spotted. They stay on this phone."
                } else {
                    "$userCameraCount added by you (white ring on the map). They stay on this phone unless you export them."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Neon.TextDim
            )
            if (userCameraCount > 0) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onExportUserCameras) { Text("Export as GeoJSON") }
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("DATA")
            Text(
                "Camera locations come from OpenStreetMap volunteers. Areas you view are cached on this " +
                    "phone for offline use and refreshed after 7 days.",
                style = MaterialTheme.typography.bodySmall,
                color = Neon.TextDim
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onClearCache) { Text("Clear cached camera data") }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Neon.Cyan,
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun SwitchRow(
    dotColor: androidx.compose.ui.graphics.Color?,
    label: String,
    trailing: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dotColor != null) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(12.dp))
        } else {
            Spacer(Modifier.width(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Neon.Cyan, checkedThumbColor = Neon.Ink)
        )
    }
}

// ---------------------------------------------------------------- about

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Neon.PanelSolid,
        title = { Text("Signal Vision", color = Neon.Cyan) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Shows the invisible signals around you: the Wi-Fi networks and Bluetooth devices nearby, " +
                        "their strength in the room through the camera (AR), a map of where they are as you walk around, " +
                        "the infrared light night-vision cameras give off, and cameras mapped on OpenStreetMap. Signals that look like cameras are flagged."
                )
                Text(
                    "It only listens. It never connects to devices or networks, views camera feeds or logs in to anything.",
                    color = Neon.Green
                )
                Text(
                    "Camera data © OpenStreetMap contributors, available under the Open Database License (ODbL). " +
                        "Coverage depends on volunteer mapping: an empty area doesn't mean there are no cameras."
                )
                Text("Map tiles: OpenFreeMap, © OpenMapTiles, data © OpenStreetMap contributors.")
                Text(
                    "Privacy: your location stays on this phone. The app only sends the map area you're viewing " +
                        "to a public OpenStreetMap search service (QLever by the University of Freiburg, or an " +
                        "Overpass API server) to look up cameras, and requests map tiles. The scanner analyses the " +
                        "camera picture on the phone and never records or uploads it. The signal scan only listens to " +
                        "Wi-Fi and Bluetooth signals that devices broadcast openly, never connects to them, and keeps " +
                        "the list in memory on the phone. Recording (the red button) saves signal readings with " +
                        "your GPS position in a database on this phone only: it's never uploaded or backed up, " +
                        "and you can delete it any time from the signal log on the map. Cameras you add yourself " +
                        "are also kept on this phone only, unless you export them or add them to OpenStreetMap. " +
                        "The AR view's cell layer reads the mobile network strength your phone already measures and " +
                        "keeps it in memory only. Extras › Ultrasound analyses the microphone a fraction of a second " +
                        "at a time and never records or sends audio; the SDR only receives.",
                    color = Neon.TextDim
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}
