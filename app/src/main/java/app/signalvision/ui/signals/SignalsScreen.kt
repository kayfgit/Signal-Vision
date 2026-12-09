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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.data.BleScanner
import app.signalvision.data.WifiScanner
import app.signalvision.log.Recording
import app.signalvision.signals.Finder
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import app.signalvision.signals.Trend
import app.signalvision.ui.log.RecordIconButton
import app.signalvision.ui.log.rememberRecordToggle
import app.signalvision.ui.startActivitySafely
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
import kotlinx.coroutines.delay

/** What Android needs before it lists nearby Wi-Fi networks and Bluetooth devices. */
internal val scanPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

@Composable
fun SignalsScreen(vm: SignalsViewModel, onAbout: () -> Unit) {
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

    fun open(action: String) = context.startActivitySafely(Intent(action))
    val openAppSettings = {
        context.startActivitySafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    }

    Box(Modifier.fillMaxSize().background(Neon.Ink)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Header(sources, finderOpen = selectedId != null, onCloseFinder = { vm.select(null) }, onAbout = onAbout)

            val banners = banners(wifiState, bleState)
            banners.forEach { b ->
                Banner(b.text, b.action) {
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

            val f = finder
            if (selectedId != null && f != null) {
                FinderPanel(f)
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SignalsViewModel.Filter.entries.forEach { f -> Chip(f.label, filter == f) { vm.setFilter(f) } }
                }
                val visible = vm.visible(sources, filter)
                if (visible.isEmpty()) {
                    EmptyState(scanning = wifiState == WifiScanner.State.SCANNING || bleState == BleScanner.State.SCANNING, filter)
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(visible, key = { it.id }) { s -> SourceRow(s) { vm.select(s.id) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(sources: List<SignalSource>, finderOpen: Boolean, onCloseFinder: () -> Unit, onAbout: () -> Unit) {
    val wifi = sources.count { it.kind == SignalKind.WIFI }
    val ble = sources.size - wifi
    val flagged = sources.count { it.assessment.level != Suspicion.NONE }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Neon.Panel, RoundedCornerShape(12.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(12.dp))
            .padding(start = if (finderOpen) 0.dp else 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (finderOpen) {
            IconButton(onClick = onCloseFinder) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to the list", tint = Neon.Cyan)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(if (finderOpen) "SIGNAL FINDER" else "SIGNAL VISION", style = HudTitle, color = Neon.Cyan)
            Text(
                "$wifi WI-FI · $ble BLUETOOTH" + if (flagged > 0) " · $flagged CAMERA-LIKE" else "",
                style = MaterialTheme.typography.labelSmall,
                color = Neon.TextDim
            )
        }
        val recording by Recording.state.collectAsStateWithLifecycle()
        RecordIconButton(recording, rememberRecordToggle())
        IconButton(onClick = onAbout) { Icon(Icons.Outlined.Info, "About", tint = Neon.TextDim) }
    }
}

private enum class Fix { PERMISSION, LOCATION, BLUETOOTH, WIFI, RETRY, NONE }

private data class BannerInfo(val text: String, val action: String?, val fix: Fix)

private fun banners(wifi: WifiScanner.State, ble: BleScanner.State): List<BannerInfo> {
    val out = ArrayList<BannerInfo>()
    if (wifi == WifiScanner.State.NO_PERMISSION || ble == BleScanner.State.NO_PERMISSION) {
        out += BannerInfo(
            "Android only lists nearby Wi-Fi networks and Bluetooth devices to apps with location and nearby-devices access. " +
                "Nothing is sent anywhere.",
            "ALLOW",
            Fix.PERMISSION
        )
        return out
    }
    if (wifi == WifiScanner.State.LOCATION_OFF || ble == BleScanner.State.LOCATION_OFF) {
        out += BannerInfo("Location is off. Android needs it on to scan for Wi-Fi networks.", "TURN ON", Fix.LOCATION)
    }
    if (wifi == WifiScanner.State.WIFI_OFF) out += BannerInfo("Wi-Fi is off, so Wi-Fi networks can't be listed.", "TURN ON", Fix.WIFI)
    if (ble == BleScanner.State.BLUETOOTH_OFF) {
        out += BannerInfo("Bluetooth is off, so Bluetooth devices can't be listed.", "TURN ON", Fix.BLUETOOTH)
    }
    if (ble == BleScanner.State.FAILED) out += BannerInfo("The Bluetooth scan stopped unexpectedly.", "RETRY", Fix.RETRY)
    if (wifi == WifiScanner.State.THROTTLED) {
        out += BannerInfo(
            "Android allows about 4 Wi-Fi scans every 2 minutes, so Wi-Fi updates slowly. " +
                "Developer options › \"Wi-Fi scan throttling\" off makes it faster.",
            null,
            Fix.NONE
        )
    }
    return out
}

@Composable
private fun Banner(text: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Neon.PanelSolid, RoundedCornerShape(10.dp))
            .border(1.dp, Neon.Yellow.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = Neon.Yellow, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action, color = Neon.Cyan) }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Neon.Cyan,
            selectedLabelColor = Neon.Ink,
            labelColor = Neon.Cyan
        )
    )
}

@Composable
private fun EmptyState(scanning: Boolean, filter: SignalsViewModel.Filter) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            when {
                !scanning -> "Not scanning."
                filter == SignalsViewModel.Filter.FLAGGED -> "Nothing that looks like a camera so far."
                else -> "Listening for signals…"
            },
            style = MaterialTheme.typography.titleSmall
        )
        Text(
            if (filter == SignalsViewModel.Filter.FLAGGED) {
                "Phones only see cameras that broadcast their own Wi-Fi network or Bluetooth signal (many do during setup, " +
                    "and cheap ones all the time). A camera connected to someone's router is invisible here, so an empty " +
                    "list doesn't mean there are no cameras."
            } else {
                "Wi-Fi networks and Bluetooth devices around you appear here, strongest first. Tap one to track it down " +
                    "with the finder, or open the AR tab to see its strength in the room."
            },
            style = MaterialTheme.typography.bodySmall,
            color = Neon.TextDim
        )
    }
}

private fun suspicionColor(level: Suspicion) = when (level) {
    Suspicion.LIKELY -> Neon.Magenta
    Suspicion.POSSIBLE -> Neon.Yellow
    Suspicion.NONE -> Neon.Cyan
}

private fun displayName(s: SignalSource) = s.name ?: if (s.kind == SignalKind.WIFI) "Hidden network" else "Unnamed device"

private fun band(mhz: Int?) = when (mhz) {
    null -> null
    in 2400..2500 -> "2.4 GHz"
    in 4900..5900 -> "5 GHz"
    in 5925..7125 -> "6 GHz"
    else -> "$mhz MHz"
}

@Composable
private fun SourceRow(s: SignalSource, onClick: () -> Unit) {
    val color = suspicionColor(s.assessment.level)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Neon.Panel, RoundedCornerShape(10.dp))
            .border(1.dp, if (s.assessment.level == Suspicion.NONE) Neon.Line else color.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (s.kind == SignalKind.WIFI) Icons.Filled.Wifi else Icons.Filled.Bluetooth,
            if (s.kind == SignalKind.WIFI) "Wi-Fi network" else "Bluetooth device",
            tint = color,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    displayName(s),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (s.connected) Badge("CONNECTED", Neon.Green)
                if (s.assessment.level != Suspicion.NONE) Badge("CAMERA?", color)
            }
            val details = listOfNotNull(
                s.vendor?.name,
                if (s.privateAddress) "private address" else s.address,
                band(s.frequencyMhz)
            ).joinToString(" · ")
            Text(details, style = MaterialTheme.typography.labelSmall, color = Neon.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (s.assessment.reasons.isNotEmpty()) {
                Text(s.assessment.reasons.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = color)
            }
        }
        Spacer(Modifier.width(8.dp))
        SignalBars(Finder.strength(s.smoothedRssi), color)
        Spacer(Modifier.width(6.dp))
        Text("${s.smoothedRssi.toInt()}", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
        color = color,
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)
    )
}

@Composable
private fun SignalBars(strength: Float, color: Color) {
    Canvas(Modifier.size(width = 22.dp, height = 16.dp)) {
        val bars = 4
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val h = size.height * (i + 1) / bars
            val lit = strength >= (i + 0.5f) / bars
            drawRect(
                if (lit) color else Neon.Line,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h)
            )
        }
    }
}

@Composable
private fun FinderPanel(f: SignalsViewModel.FinderState) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var sound by rememberSaveable { mutableStateOf(false) }
    var vibrate by rememberSaveable { mutableStateOf(true) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }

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

    val color = if (f.lost) Neon.TextDim else lerp(Neon.Cyan, Neon.Magenta, f.strength)
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .background(Neon.Panel, RoundedCornerShape(16.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(16.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(displayName(f.source), style = HudTitle, color = Neon.Cyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(
                if (f.source.kind == SignalKind.WIFI) "Wi-Fi" else "Bluetooth",
                f.source.vendor?.name,
                if (f.source.privateAddress) "private address" else f.source.address
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = Neon.TextDim
        )
        if (f.source.assessment.reasons.isNotEmpty()) {
            Text(
                f.source.assessment.reasons.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = suspicionColor(f.source.assessment.level)
            )
        }

        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 14.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(Neon.Line, 120f, 300f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                drawArc(color, 120f, 300f * f.strength, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "${(f.strength * 100).toInt()}%",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 44.sp,
                    color = color
                )
                Text("${f.source.smoothedRssi.toInt()} dBm", style = MaterialTheme.typography.labelMedium, color = Neon.TextDim)
                Text("≈ ${formatDistance(f.distanceMeters)} (rough)", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
            }
        }

        val (trendText, trendColor) = when {
            f.lost -> "SIGNAL LOST · ${f.msSinceSeen / 1000} s AGO" to Neon.TextDim
            f.trend == Trend.WARMER -> "▲ WARMER · KEEP GOING" to Neon.Magenta
            f.trend == Trend.COLDER -> "▼ COLDER · TURN AROUND" to Neon.Cyan
            f.trend == Trend.STEADY -> "● STEADY · TRY ANOTHER DIRECTION" to Neon.Yellow
            else -> "WALK SLOWLY TO START" to Neon.TextDim
        }
        Text(trendText, style = HudTitle.copy(fontSize = 13.sp), color = trendColor)

        Sparkline(f, Modifier.fillMaxWidth().height(56.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vibrate = !vibrate }) {
                Icon(
                    Icons.Filled.Vibration,
                    if (vibrate) "Vibration on" else "Vibration off",
                    tint = if (vibrate) Neon.Cyan else Neon.TextDim
                )
            }
            IconButton(onClick = { sound = !sound }) {
                Icon(if (sound) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, if (sound) "Sound on" else "Sound off", tint = Neon.Cyan)
            }
        }
        Text(
            if (f.source.kind == SignalKind.WIFI) {
                "Wi-Fi updates every few seconds at best (Android limits scans). Walk slowly and pause for a reading. " +
                    "Your body blocks the signal: turn around slowly to find the strongest direction."
            } else {
                "Hold the phone in front of you and turn slowly: your body blocks the signal, so it's strongest " +
                    "when you face the device. Distance is only a ballpark; walls and reflections change it a lot."
            },
            style = MaterialTheme.typography.bodySmall,
            color = Neon.TextDim
        )
    }
}

@Composable
private fun Sparkline(f: SignalsViewModel.FinderState, modifier: Modifier) {
    val color = Neon.Cyan
    Canvas(modifier) {
        drawRect(Neon.Line, style = Stroke(1.dp.toPx()))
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
        drawPath(path, color, style = Stroke(2.dp.toPx()))
    }
}

private fun formatDistance(m: Float) = when {
    m < 1f -> "<1 m"
    m < 10f -> "%.0f m".format(m)
    m < 100f -> "${(m / 5).toInt() * 5} m"
    else -> ">100 m"
}
