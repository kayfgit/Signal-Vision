package app.signalvision.ui

import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.signalvision.data.Camera
import app.signalvision.data.CameraKind
import app.signalvision.data.Geo
import app.signalvision.data.Sector
import app.signalvision.data.TagParser
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.SectionLabel
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.common.SwitchRow
import app.signalvision.ui.theme.Blackout
import kotlin.math.roundToInt

// ---------------------------------------------------------------- detail card

/** A card floating at the bottom of the map. */
@Composable
fun MapCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(10.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Blackout.Surface)
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 10.dp, top = 10.dp, bottom = 16.dp)
    ) { content() }
}

/** Kicker line with a close button, then a title: the top of every map card. */
@Composable
fun MapCardTitle(
    kicker: String,
    title: String,
    onClose: () -> Unit,
    kickerColor: androidx.compose.ui.graphics.Color = Blackout.TextDim,
    dot: androidx.compose.ui.graphics.Color? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) {
            Dot(dot)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            kicker,
            style = MaterialTheme.typography.labelMedium,
            color = kickerColor,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = Blackout.TextDim) }
    }
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(end = 12.dp),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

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
    var more by remember(camera.id) { mutableStateOf(false) }
    var confirmDelete by remember(camera.id) { mutableStateOf(false) }
    MapCard(modifier) {
        MapCardTitle(
            kicker = camera.kind.label + if (camera.isUserAdded) " · yours" else "",
            title = camera.name ?: camera.operator ?: "Unnamed ${if (camera.kind == CameraKind.GUARD) "post" else "camera"}",
            onClose = onClose,
            dot = kindColor(camera.kind.color)
        )

        Column(Modifier.padding(top = 14.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (userLocation != null) {
                val d = Geo.distance(userLocation.latitude, userLocation.longitude, camera.lat, camera.lon)
                val b = Geo.bearing(userLocation.latitude, userLocation.longitude, camera.lat, camera.lon)
                InfoRow("Distance", "${Geo.formatDistance(d)} ${TagParser.compassName(b)}")
            }
            if (camera.kind != CameraKind.GUARD) InfoRow("Facing", facingText(camera))
            camera.area?.let { InfoRow("Watching", areaText(it)) }
            camera.tags["note"]?.takeIf { camera.isUserAdded }?.let { InfoRow("Note", it) }
            if (more) {
                camera.operator?.takeIf { it != camera.name }?.let { InfoRow("Operator", it) }
                camera.zone?.let { InfoRow("Zone", it.replace('_', ' ')) }
                camera.mount?.let { InfoRow("Mount", it.replace('_', ' ')) }
                camera.manufacturer?.let { InfoRow("Maker", it) }
                camera.lastChecked?.let { InfoRow(if (camera.isUserAdded) "Saved" else "Checked", it) }
                InfoRow("Source", if (camera.isUserAdded) "This phone" else "OSM ${camera.osmType} ${camera.osmId}")
            }
        }

        Row(
            Modifier.padding(top = 16.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrimaryButton("Directions", onDirections)
            if (userActions == null) {
                QuietButton("OSM", onOpenOsm)
            } else {
                QuietButton("Edit", userActions.onEdit)
                QuietButton("Move", userActions.onMove)
            }
            Spacer(Modifier.weight(1f))
            QuietButton(if (more) "Less" else "More", { more = !more }, color = Blackout.TextDim)
        }
        if (more) {
            if (userActions != null) {
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    QuietButton("Add to OpenStreetMap", userActions.onAddToOsm)
                    Spacer(Modifier.weight(1f))
                    if (confirmDelete) {
                        QuietButton("Keep", { confirmDelete = false })
                        QuietButton("Delete", userActions.onDelete, color = Blackout.Red)
                    } else {
                        QuietButton("Delete", { confirmDelete = true }, color = Blackout.Red)
                    }
                }
            }
            if (camera.tags.isNotEmpty() && !camera.isUserAdded) {
                SelectionContainer {
                    Column(Modifier.padding(top = 8.dp, end = 12.dp)) {
                        camera.tags.toSortedMap().forEach { (k, v) ->
                            Text(
                                "$k = $v",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = Blackout.TextFaint
                            )
                        }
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
        Text(label, style = MaterialTheme.typography.bodySmall, color = Blackout.TextDim, modifier = Modifier.width(92.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun facingText(c: Camera): String {
    if (c.directions.isEmpty()) return "Unknown"
    return c.directions.joinToString("; ") { sectorText(it) }
}

private fun sectorText(s: Sector): String {
    if (s.width >= 360.0) return "All around"
    return "${TagParser.compassName(s.center)} · ${s.center.roundToInt()}°"
}

private fun areaText(v: String) = when (v) {
    "public" -> "Public space"
    "outdoor" -> "Private, outdoors"
    "indoor" -> "Indoors"
    else -> v
}

// ---------------------------------------------------------------- nearby list

@Composable
fun NearbySheet(items: List<MapViewModel.Nearby>, fromUser: Boolean, onPick: (Camera) -> Unit, onDismiss: () -> Unit) {
    Sheet(onDismiss, title = if (fromUser) "Nearest to you" else "Nearest to map centre") {
        if (items.isEmpty()) {
            Text(
                "Nothing loaded yet. Zoom in.",
                style = MaterialTheme.typography.bodyMedium,
                color = Blackout.TextDim,
                modifier = Modifier.padding(24.dp)
            )
        }
        LazyColumn {
            items(items, key = { it.camera.id }) { n ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(n.camera) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Dot(kindColor(n.camera.kind.color))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.camera.kind.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        val sub = n.camera.name ?: n.camera.operator
                        if (sub != null) {
                            Text(
                                sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = Blackout.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${Geo.formatDistance(n.distanceM)} ${TagParser.compassName(n.bearing)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Blackout.TextDim
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- layers

@Composable
fun LayersSheet(
    settings: MapSettings,
    counts: Map<CameraKind, Int>,
    onToggleKind: (CameraKind) -> Unit,
    onCones: (Boolean) -> Unit,
    onStyle: (MapStyle) -> Unit,
    onReload: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
    userCameraCount: Int = 0,
    onExportUserCameras: () -> Unit = {}
) {
    Sheet(onDismiss, title = "Layers") {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Segmented(MapStyle.entries, settings.style, { it.label }, onStyle, Modifier.fillMaxWidth().padding(top = 8.dp))

            SectionLabel("Cameras")
            CameraKind.entries.forEach { kind ->
                SwitchRow(
                    label = kind.label,
                    checked = kind in settings.enabledKinds,
                    onChange = { onToggleKind(kind) },
                    detail = counts[kind]?.takeIf { it > 0 }?.let { "$it in view" },
                    dot = kindColor(kind.color)
                )
            }
            SwitchRow(label = "View cones", checked = settings.showCones, onChange = onCones)

            SectionLabel("Yours")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (userCameraCount == 0) "None yet. Tap + on the map." else "$userCameraCount on this phone",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (userCameraCount == 0) Blackout.TextDim else Blackout.Text,
                    modifier = Modifier.weight(1f)
                )
                if (userCameraCount > 0) QuietButton("Export", onExportUserCameras)
            }

            SectionLabel("Data")
            Row {
                QuietButton("Reload area", onReload)
                QuietButton("Clear cache", onClearCache, color = Blackout.TextDim)
            }
            Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = Blackout.TextFaint)
        }
    }
}

// ---------------------------------------------------------------- about

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Blackout.Surface,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Signal Vision") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("See the invisible signals around you.", style = MaterialTheme.typography.bodyMedium)
                AboutLine("Listens only", "Never connects to devices, networks or camera feeds.")
                AboutLine(
                    "Stays on your phone",
                    "Scans, recordings, Tracker Guard's checks, your cameras, camera and microphone analysis. Only the map area you view " +
                        "is sent, to look up cameras (QLever or Overpass) and load tiles."
                )
                AboutLine(
                    "Data",
                    "Cameras © OpenStreetMap contributors, ODbL. Tiles: OpenFreeMap, © OpenMapTiles. " +
                        "An empty area doesn't mean there are no cameras."
                )
            }
        },
        confirmButton = { QuietButton("Done", onDismiss) }
    )
}

@Composable
private fun AboutLine(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(body, style = MaterialTheme.typography.bodySmall, color = Blackout.TextDim)
    }
}
