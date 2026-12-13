package app.signalvision.ui.signals

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.data.BleScanner
import app.signalvision.data.WifiScanner
import app.signalvision.log.GuardStatus
import app.signalvision.log.Recording
import app.signalvision.log.TrackerGuard
import app.signalvision.signals.Finder
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import app.signalvision.signals.Trend
import app.signalvision.signals.label
import app.signalvision.signals.makerName
import app.signalvision.ui.common.FeatureTile
import app.signalvision.ui.common.Notice
import app.signalvision.ui.common.RoundButton
import app.signalvision.ui.common.ScreenHeader
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.log.RecordIconButton
import app.signalvision.ui.log.rememberRecordToggle
import app.signalvision.ui.startActivitySafely
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric
import kotlinx.coroutines.delay

/** What Android needs before it lists nearby Wi-Fi networks and Bluetooth devices. */
internal val scanPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

@Composable
fun SignalsScreen(vm: SignalsViewModel, onAbout: () -> Unit, onRoomCheck: () -> Unit = {}) {
    val context = LocalContext.current
    val selectedId by vm.selectedId.collectAsStateWithLifecycle()
    BackHandler(enabled = selectedId != null) { vm.select(null) }

    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedOnce = true
        vm.restart()
    }
    fun allGranted() = scanPermissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    LaunchedEffect(Unit) { if (!allGranted()) launcher.launch(scanPermissions) }

    // Scan only while the screen is visible.
    LifecycleResumeEffect(Unit) {
        vm.start()
        onPauseOrDispose { vm.stop() }
    }

    val sources by vm.sources.collectAsStateWithLifecycle()
    val wifiState by vm.wifiState.collectAsStateWithLifecycle()
    val bleState by vm.bleState.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val finder by vm.finder.collectAsStateWithLifecycle()
    val trackerAlerts by vm.trackerAlerts.collectAsStateWithLifecycle()
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var guardOpen by rememberSaveable { mutableStateOf(false) }
    val guard by TrackerGuard.status.collectAsStateWithLifecycle()
    // Re-checked on every return to the screen (e.g. from settings).
    var guardProblem by remember { mutableStateOf(false) }
    LifecycleResumeEffect(guard, guardOpen) {
        TrackerGuard.load(context)
        guardProblem = guard.enabled && (TrackerGuard.problem(context) != null || guard.overdue(System.currentTimeMillis()))
        onPauseOrDispose { }
    }
    val renaming = renamingId?.let { id -> sources.find { it.id == id } ?: finder?.source?.takeIf { it.id == id } }

    fun open(action: String) = context.startActivitySafely(Intent(action))
    val openAppSettings = {
        context.startActivitySafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Blackout.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp)
    ) {
        val f = finder
        val finderOpen = selectedId != null && f != null
        if (finderOpen) {
            ScreenHeader(
                title = f.source.label,
                subtitle = kindName(f.source),
                leading = {
                    IconButton(onClick = { vm.select(null) }, modifier = Modifier.padding(end = 4.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to the list")
                    }
                }
            ) {
                IconButton(onClick = { detailsOpen = true }) {
                    Icon(Icons.Outlined.Info, "Everything about this signal", tint = Blackout.TextDim)
                }
                IconButton(onClick = { renamingId = f.source.id }) {
                    Icon(Icons.Outlined.Edit, "Name this signal", tint = Blackout.TextDim)
                }
            }
        } else {
            ListHeader(sources, onAbout, onRoomCheck, guard, guardProblem, onGuard = { guardOpen = true })
        }

        banners(wifiState, bleState).forEach { b ->
            Notice(
                b.text,
                Modifier.padding(top = 8.dp),
                color = if (b.fix == Fix.NONE) Blackout.TextDim else Blackout.Amber,
                action = b.action
            ) {
                when (b.fix) {
                    Fix.PERMISSION -> if (askedOnce && !allGranted()) openAppSettings() else launcher.launch(scanPermissions)
                    Fix.LOCATION -> open(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    Fix.BLUETOOTH -> open(Settings.ACTION_BLUETOOTH_SETTINGS)
                    Fix.WIFI -> open(Settings.ACTION_WIFI_SETTINGS)
                    Fix.RETRY -> vm.restart()
                    Fix.NONE -> Unit
                }
            }
        }

        if (finderOpen) {
            trackerAlerts.find { it.id == f.source.id }?.let { a ->
                Notice("Has been near you ${a.summary}", Modifier.padding(top = 8.dp), color = Blackout.Red)
            }
            FinderPanel(f)
        } else {
            trackerAlerts.forEach { a ->
                TrackerBanner(a, Modifier.padding(top = 12.dp), onFind = { vm.select(a.id) }, onMine = { vm.ignoreTracker(a.id) })
            }
            Segmented(
                SignalsViewModel.Filter.entries,
                filter,
                { it.label },
                vm::setFilter,
                Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)
            )
            val visible = vm.visible(sources, filter)
            if (visible.isEmpty()) {
                EmptyState(scanning = wifiState == WifiScanner.State.SCANNING || bleState == BleScanner.State.SCANNING, filter)
            } else {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(visible, key = { it.id }) { s ->
                        SourceRow(s, onLongClick = { renamingId = s.id }) { vm.select(s.id) }
                    }
                }
            }
        }
    }

    if (guardOpen) TrackerGuardSheet(onDismiss = { guardOpen = false })
    renaming?.let { s -> RenameSheet(s, onSave = { vm.rename(s.id, it) }, onDismiss = { renamingId = null }) }
    finder?.source?.takeIf { detailsOpen && selectedId != null }?.let { s -> DetailsSheet(s, onDismiss = { detailsOpen = false }) }
}

@Composable
internal fun ListHeader(
    sources: List<SignalSource>,
    onAbout: () -> Unit,
    onRoomCheck: () -> Unit = {},
    guard: GuardStatus = GuardStatus(),
    guardProblem: Boolean = false,
    onGuard: () -> Unit = {}
) {
    val flagged = sources.count { it.assessment.level != Suspicion.NONE }
    ScreenHeader(
        title = "Signals",
        subtitle = if (sources.isEmpty()) "Listening" else "${sources.size} nearby",
        subtitleAlert = if (flagged > 0) "$flagged camera-like" else null
    ) {
        val recording by Recording.state.collectAsStateWithLifecycle()
        RecordIconButton(recording, rememberRecordToggle())
        IconButton(onClick = onAbout) { Icon(Icons.Outlined.Info, "About", tint = Blackout.TextDim) }
    }
    // The two "am I being watched or followed?" tools, up front.
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FeatureTile(Icons.Outlined.CenterFocusWeak, "Room check", "2-minute check", onRoomCheck, Modifier.weight(1f))
        FeatureTile(
            Icons.Outlined.Shield,
            "Tracker Guard",
            when {
                !guard.enabled -> "Off"
                guardProblem -> "Needs attention"
                else -> "On"
            },
            onGuard,
            Modifier.weight(1f),
            statusColor = when {
                !guard.enabled -> Blackout.TextFaint
                guardProblem -> Blackout.Amber
                else -> Blackout.Green
            }
        )
    }
}

internal enum class Fix { PERMISSION, LOCATION, BLUETOOTH, WIFI, RETRY, NONE }

internal data class BannerInfo(val text: String, val action: String?, val fix: Fix)

internal fun banners(wifi: WifiScanner.State, ble: BleScanner.State): List<BannerInfo> {
    val out = ArrayList<BannerInfo>()
    if (wifi == WifiScanner.State.NO_PERMISSION || ble == BleScanner.State.NO_PERMISSION) {
        out += BannerInfo("Needs location and nearby-devices access", "Allow", Fix.PERMISSION)
        return out
    }
    if (wifi == WifiScanner.State.LOCATION_OFF || ble == BleScanner.State.LOCATION_OFF) {
        out += BannerInfo("Location is off", "Turn on", Fix.LOCATION)
    }
    if (wifi == WifiScanner.State.WIFI_OFF) out += BannerInfo("Wi-Fi is off", "Turn on", Fix.WIFI)
    if (ble == BleScanner.State.BLUETOOTH_OFF) out += BannerInfo("Bluetooth is off", "Turn on", Fix.BLUETOOTH)
    if (ble == BleScanner.State.FAILED) out += BannerInfo("Bluetooth scan stopped", "Retry", Fix.RETRY)
    if (wifi == WifiScanner.State.THROTTLED) out += BannerInfo("Wi-Fi updates slowly (Android limit)", null, Fix.NONE)
    return out
}

@Composable
internal fun EmptyState(scanning: Boolean, filter: SignalsViewModel.Filter) {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            if (filter == SignalsViewModel.Filter.FLAGGED) Icons.Outlined.Videocam else Icons.Outlined.Sensors,
            null,
            tint = Blackout.TextFaint,
            modifier = Modifier.size(40.dp)
        )
        Text(
            when {
                !scanning -> "Not scanning"
                filter == SignalsViewModel.Filter.FLAGGED -> "No camera-like signals"
                else -> "Listening…"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Blackout.TextDim
        )
        if (filter == SignalsViewModel.Filter.FLAGGED) {
            Text(
                "Cameras on someone's router stay invisible",
                style = MaterialTheme.typography.bodySmall,
                color = Blackout.TextFaint
            )
        }
    }
}

private fun suspicionColor(level: Suspicion) = when (level) {
    Suspicion.LIKELY -> Blackout.Red
    Suspicion.POSSIBLE -> Blackout.Amber
    Suspicion.NONE -> Blackout.Text
}

/**
 * The one detail under a row's name. Bluetooth: who made it, unless the name already says so ("AirPods Pro" needs
 * "Apple", "Apple device" doesn't). Wi-Fi: the router it shares, its model or maker, and the band.
 */
internal fun rowDetail(s: SignalSource): String? {
    val maker = s.makerName?.takeUnless { s.label.contains(it, ignoreCase = true) }
    if (s.kind == SignalKind.BLE) return maker
    val what = s.sameRouterAs?.let { "Same router as $it" } ?: s.network?.wpsDevice?.model?.takeUnless { it == s.label } ?: maker
    return listOfNotNull(what, band(s.frequencyMhz)).joinToString(" · ").ifEmpty { null }
}

private fun kindName(s: SignalSource) = listOfNotNull(
    if (s.kind ==
        SignalKind.WIFI
    ) {
        "Wi-Fi"
    } else {
        "Bluetooth"
    },
    s.makerName,
    // Named (by you or itself): still say what kind of device it is.
    s.identity?.takeIf { it.specificity > Identity.MAKER && (s.customName != null || s.name != null) }?.label,
    // Renamed: still say what it calls itself.
    s.name?.takeIf { s.customName != null }
).joinToString(" · ")

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SourceRow(s: SignalSource, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val flagged = s.assessment.level != Suspicion.NONE
    val color = suspicionColor(s.assessment.level)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (onLongClick == null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier.combinedClickable(onLongClickLabel = "Name this signal", onLongClick = onLongClick, onClick = onClick)
                }
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).background(if (flagged) color.copy(alpha = 0.14f) else Blackout.Surface, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                when {
                    flagged -> Icons.Outlined.Videocam
                    s.kind == SignalKind.WIFI -> Icons.Filled.Wifi
                    else -> Icons.Filled.Bluetooth
                },
                if (s.kind == SignalKind.WIFI) "Wi-Fi network" else "Bluetooth device",
                tint = if (flagged) color else Blackout.TextDim,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(s.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (sub, subColor) = when {
                s.connected -> "Connected" to Blackout.Green

                flagged -> "Camera-like" to color

                else -> (rowDetail(s) ?: band(s.frequencyMhz) ?: if (s.privateAddress) "Private address" else s.address) to
                    Blackout.TextDim
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        SignalBars(Finder.strength(s.smoothedRssi), Blackout.Text)
    }
}

@Composable
private fun SignalBars(strength: Float, color: Color) {
    Canvas(Modifier.size(width = 18.dp, height = 14.dp)) {
        val bars = 4
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val h = size.height * (i + 1) / bars
            val lit = strength >= (i + 0.5f) / bars
            drawRoundRect(
                if (lit) color else Blackout.Line,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}

@Composable
internal fun ColumnScope.FinderPanel(f: SignalsViewModel.FinderState) {
    val haptics = LocalHapticFeedback.current
    var sound by rememberSaveable { mutableStateOf(false) }
    var vibrate by rememberSaveable { mutableStateOf(true) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { tone?.release() } } }

    // Geiger-counter ticks: faster as the signal gets stronger.
    val latest by rememberUpdatedState(f)
    val soundOn by rememberUpdatedState(sound)
    val vibrateOn by rememberUpdatedState(vibrate)
    LaunchedEffect(f.source.id) {
        while (true) {
            val s = latest
            if (!s.lost) {
                if (vibrateOn) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                if (soundOn) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 30)
            }
            delay((1200 - 1080 * s.strength).toLong().coerceAtLeast(120))
        }
    }

    val ring = if (f.lost) Blackout.TextFaint else Blackout.Text
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (f.source.assessment.level != Suspicion.NONE) {
            Text(
                f.source.assessment.reasons.firstOrNull() ?: "Camera-like",
                style = MaterialTheme.typography.bodySmall,
                color = suspicionColor(f.source.assessment.level),
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(24.dp))
        Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 6.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    Blackout.SurfaceHigh,
                    135f,
                    270f,
                    false,
                    Offset(inset, inset),
                    arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                drawArc(ring, 135f, 270f * f.strength, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "${(f.strength * 100).toInt()}",
                        style = Numeric,
                        fontWeight = FontWeight.Light,
                        fontSize = 72.sp,
                        color = ring
                    )
                    Text("%", fontSize = 22.sp, color = Blackout.TextDim, modifier = Modifier.padding(bottom = 16.dp, start = 2.dp))
                }
                Text(
                    "${f.source.smoothedRssi.toInt()} dBm · ~${formatDistance(f.distanceMeters)}",
                    style = MaterialTheme.typography.bodySmall.merge(Numeric),
                    color = Blackout.TextDim
                )
            }
        }

        val (trendText, trendColor) = when {
            f.lost -> "Lost · ${f.msSinceSeen / 1000} s ago" to Blackout.TextDim
            f.trend == Trend.WARMER -> "Warmer" to Blackout.Green
            f.trend == Trend.COLDER -> "Colder" to Blackout.Blue
            f.trend == Trend.STEADY -> "Steady" to Blackout.TextDim
            else -> "Walk slowly" to Blackout.TextDim
        }
        Text(trendText, style = MaterialTheme.typography.titleLarge, color = trendColor)
        Spacer(Modifier.height(28.dp))

        Sparkline(f, Modifier.fillMaxWidth().height(48.dp))
        Spacer(Modifier.height(20.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RoundButton(
                Icons.Filled.Vibration,
                if (vibrate) "Vibration on" else "Vibration off",
                { vibrate = !vibrate },
                active = vibrate
            )
            RoundButton(
                if (sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                if (sound) "Sound on" else "Sound off",
                { sound = !sound },
                active = sound
            )
        }
        if (f.source.kind == SignalKind.WIFI && !f.source.connected) {
            Spacer(Modifier.height(16.dp))
            Text("Wi-Fi updates every few seconds", style = MaterialTheme.typography.bodySmall, color = Blackout.TextFaint)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Sparkline(f: SignalsViewModel.FinderState, modifier: Modifier) {
    Canvas(modifier) {
        drawLine(Blackout.Line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        val h = f.history
        if (h.size < 2) return@Canvas
        val end = h.last().timeMs
        val start = end - 60_000
        val path = Path()
        h.forEachIndexed { i, s ->
            val x = ((s.timeMs - start).toFloat() / 60_000f).coerceIn(0f, 1f) * size.width
            val y = size.height * (1f - Finder.strength(s.rssi.toFloat()))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Blackout.Text, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

private fun formatDistance(m: Float) = when {
    m < 1f -> "<1 m"
    m < 10f -> "%.0f m".format(m)
    m < 100f -> "${(m / 5).toInt() * 5} m"
    else -> ">100 m"
}
