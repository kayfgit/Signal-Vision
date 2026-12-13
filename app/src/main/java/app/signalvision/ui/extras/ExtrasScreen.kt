package app.signalvision.ui.extras

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.extras.Aircraft
import app.signalvision.extras.MagnetMonitor
import app.signalvision.extras.RtlTcp
import app.signalvision.extras.SdrClient
import app.signalvision.extras.SdrMode
import app.signalvision.extras.SdrSpectrum
import app.signalvision.extras.SdrStatus
import app.signalvision.extras.UltrasoundMonitor
import app.signalvision.extras.UwbSupport
import app.signalvision.ui.Pill
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.ScreenHeader
import app.signalvision.ui.common.SectionLabel
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric
import kotlin.math.abs

@Composable
fun ExtrasScreen(vm: ExtrasViewModel) {
    val tool by vm.tool.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.setVisible(true)
        onPauseOrDispose { vm.setVisible(false) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Blackout.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader("Extras", subtitle = "Experimental · listen only")
        Segmented(ExtraTool.entries, tool, { it.label }, vm::select, Modifier.fillMaxWidth().padding(bottom = 4.dp))
        when (tool) {
            ExtraTool.ULTRASOUND -> UltrasoundPanel(vm)
            ExtraTool.MAGNET -> MagnetPanel(vm)
            ExtraTool.UWB -> UwbPanel()
            ExtraTool.SDR -> SdrPanel(vm)
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Blackout.Surface, RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

@Composable
private fun CardTitle(text: String, color: Color = Blackout.Text) = Text(text, style = MaterialTheme.typography.titleMedium, color = color)

@Composable
private fun Note(text: String, color: Color = Blackout.TextDim) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)

/** Weak → strong for waterfalls: black, blue, yellow, red. */
private fun heat(t: Float): Color = when {
    t < 0.33f -> lerp(Blackout.Black, Blackout.Blue, t / 0.33f)
    t < 0.66f -> lerp(Blackout.Blue, Color(0xFFFFD60A), (t - 0.33f) / 0.33f)
    else -> lerp(Color(0xFFFFD60A), Blackout.Red, ((t - 0.66f) / 0.34f).coerceAtMost(1f))
}

// ---------------------------------------------------------------- ultrasound

@Composable
private fun UltrasoundPanel(vm: ExtrasViewModel) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(UltrasoundMonitor.hasPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) vm.retryUltrasound()
    }
    val frame by vm.ultrasound.collectAsStateWithLifecycle()
    val history by vm.usHistory.collectAsStateWithLifecycle()
    val seen by vm.usSeen.collectAsStateWithLifecycle()
    val error by vm.usError.collectAsStateWithLifecycle()

    Card {
        CardTitle("Ultrasound beacons")
        Note("Inaudible 18–22 kHz tones used to track phones")
        if (!granted) {
            Note("Needs the microphone. Never recorded.")
            PrimaryButton("Allow microphone", { launcher.launch(Manifest.permission.RECORD_AUDIO) })
            return@Card
        }
        error?.let {
            Note(it, Blackout.Red)
            QuietButton("Try again", vm::retryUltrasound)
        }
        val f = frame
        if (f != null) {
            Canvas(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)).background(Blackout.Black)) {
                val rows = history.size
                if (rows > 0) {
                    val rowH = size.height / HISTORY_SHOWN
                    for ((r, band) in history.take(HISTORY_SHOWN).withIndex()) {
                        val colW = size.width / band.size
                        for (k in band.indices) {
                            val t = ((band[k] - f.floorDb) / 35f).coerceIn(0f, 1f)
                            if (t > 0.05f) drawRect(heat(t), Offset(k * colW, r * rowH), Size(colW + 0.5f, rowH + 0.5f))
                        }
                    }
                }
                // Live spectrum line over the waterfall.
                val path = Path()
                f.bandDb.forEachIndexed { k, db ->
                    val x = k * size.width / (f.bandDb.size - 1)
                    val y = size.height * (1f - ((db - f.floorDb + 10f) / 50f).coerceIn(0f, 1f))
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Color.White.copy(alpha = 0.8f), style = Stroke(1.5.dp.toPx()))
                for (t in f.tones) {
                    val x = (t.frequencyHz - f.lowHz) / (f.highHz - f.lowHz) * size.width
                    drawLine(Blackout.Red, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
            }
            Row {
                Note("%.1f kHz".format(f.lowHz / 1000))
                Spacer(Modifier.weight(1f))
                Note("%.1f kHz".format(f.highHz / 1000))
            }
            if (f.tones.isEmpty()) {
                Text("No tones", style = MaterialTheme.typography.titleMedium, color = Blackout.TextDim)
            } else {
                Text(
                    "${f.tones.size} steady ${if (f.tones.size == 1) "tone" else "tones"}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Blackout.Red
                )
            }
        } else if (error == null) {
            Note("Starting…")
        }
        if (seen.isNotEmpty()) {
            SectionLabel("Heard")
            val now = System.currentTimeMillis()
            seen.take(8).forEach { t ->
                Row {
                    Text(
                        "%.2f kHz".format(t.frequencyHz / 1000),
                        style = MaterialTheme.typography.bodyMedium.merge(Numeric),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "+%.0f dB · %ds ago".format(t.snrDb, (now - t.lastSeenMs) / 1000),
                        style = MaterialTheme.typography.bodySmall.merge(Numeric),
                        color = Blackout.TextDim
                    )
                }
            }
            QuietButton("Clear", vm::clearUltrasound, color = Blackout.TextDim)
        }
        Note("Chargers and screens can whine here too", Blackout.TextFaint)
    }
}

private const val HISTORY_SHOWN = 90

// ---------------------------------------------------------------- magnetometer

@Composable
private fun MagnetPanel(vm: ExtrasViewModel) {
    val context = LocalContext.current
    val r by vm.magnet.collectAsStateWithLifecycle()
    val history by vm.magnetHistory.collectAsStateWithLifecycle()
    Card {
        CardTitle("Magnetic field")
        if (!MagnetMonitor.available(context)) {
            Note("No magnetometer on this phone")
            return@Card
        }
        Note("Sweep slowly. Magnets, speakers and metal spike it")
        val reading = r
        if (reading == null) {
            Note("Starting…")
            return@Card
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "%.0f".format(reading.microTesla),
                style = MaterialTheme.typography.displayMedium.merge(Numeric),
                fontWeight = FontWeight.Light,
                color = if (reading.spike) Blackout.Red else Blackout.Text
            )
            Spacer(Modifier.width(6.dp))
            Text("µT", style = MaterialTheme.typography.titleMedium, color = Blackout.TextDim, modifier = Modifier.padding(bottom = 8.dp))
            Spacer(Modifier.weight(1f))
            Text(
                "%+.0f".format(reading.delta),
                style = MaterialTheme.typography.titleMedium.merge(Numeric),
                color = if (reading.spike) Blackout.Red else Blackout.TextDim,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            if (history.size < 2) return@Canvas
            val lo = minOf(history.min(), reading.baseline - 20f)
            val hi = maxOf(history.max(), reading.baseline + 20f)
            fun y(v: Float) = size.height * (1f - (v - lo) / (hi - lo))
            drawLine(Blackout.Line, Offset(0f, y(reading.baseline)), Offset(size.width, y(reading.baseline)), 1.dp.toPx())
            val path = Path()
            history.forEachIndexed { i, v ->
                val x = i * size.width / (history.size - 1)
                if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
            }
            drawPath(path, if (reading.spike) Blackout.Red else Blackout.Text, style = Stroke(1.5.dp.toPx()))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Note("Earth: 25–65 µT", Blackout.TextFaint)
            Spacer(Modifier.weight(1f))
            QuietButton("Reset", vm::resetMagnet, color = Blackout.TextDim)
        }
    }
}

// ---------------------------------------------------------------- UWB

@Composable
private fun UwbPanel() {
    val context = LocalContext.current
    UwbCard(remember { UwbSupport.has(context) })
}

@Composable
internal fun UwbCard(has: Boolean) {
    Card {
        CardTitle("Ultra-wideband")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (has) Blackout.Green else Blackout.TextFaint)
            Spacer(Modifier.width(10.dp))
            Text(if (has) "This phone has UWB" else "No UWB on this phone", style = MaterialTheme.typography.bodyLarge)
        }
        Note("Android only ranges with paired devices, so unknown UWB devices can't be scanned.")
        Note("Trackers also send Bluetooth: see Signals, or Android's unknown tracker alerts.", Blackout.TextFaint)
    }
}

// ---------------------------------------------------------------- SDR

private class Preset(val label: String, val hz: Long, val mode: SdrMode, val note: String)

private val presets = listOf(
    Preset(
        "Aircraft · 1090",
        SdrClient.ADSB_HZ,
        SdrMode.ADSB,
        "Aircraft callsign, altitude and position"
    ),
    Preset("433.92 MHz", 433_920_000L, SdrMode.SPECTRUM, "Remotes, doorbells, sensors"),
    Preset("868 MHz", 868_000_000L, SdrMode.SPECTRUM, "Europe: LoRa, smart meters, alarms"),
    Preset(
        "915 MHz",
        915_000_000L,
        SdrMode.SPECTRUM,
        "Americas, Australia: LoRa, sensors"
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SdrPanel(vm: ExtrasViewModel) {
    val context = LocalContext.current
    val status by vm.sdr.status.collectAsStateWithLifecycle()
    val spectrum by vm.sdr.spectrum.collectAsStateWithLifecycle()
    val aircraft by vm.sdr.aircraft.collectAsStateWithLifecycle()
    val frames by vm.sdr.frames.collectAsStateWithLifecycle()
    var presetIndex by rememberSaveable { mutableIntStateOf(0) }
    val preset = presets[presetIndex]
    var customMhz by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(RtlTcp.DEFAULT_PORT.toString()) }
    var showNetwork by rememberSaveable { mutableStateOf(false) }
    var needsDriver by rememberSaveable { mutableStateOf(false) }
    var pendingHz by rememberSaveable { mutableLongStateOf(preset.hz) }

    fun frequency(): Long = customMhz.replace(',', '.').toDoubleOrNull()?.takeIf { preset.mode == SdrMode.SPECTRUM && it in 24.0..1766.0 }
        ?.let { (it * 1_000_000).toLong() } ?: preset.hz

    val driver = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            vm.connectSdr("127.0.0.1", RtlTcp.DEFAULT_PORT, preset.mode, pendingHz)
        } else {
            needsDriver = false
            vm.sdr.disconnect()
        }
    }
    fun startDriver() {
        pendingHz = frequency()
        val rate = if (preset.mode == SdrMode.ADSB) SdrClient.ADSB_RATE else SdrClient.SPECTRUM_RATE
        try {
            driver.launch(Intent(Intent.ACTION_VIEW, RtlTcp.driverUri(RtlTcp.DEFAULT_PORT, pendingHz, rate).toUri()))
        } catch (_: ActivityNotFoundException) {
            needsDriver = true
        }
    }

    Card {
        CardTitle("Software-defined radio")
        Note("RTL-SDR dongle over USB-OTG · 24 MHz–1.7 GHz · receive only")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEachIndexed { i, p -> Pill(p.label, i == presetIndex) { presetIndex = i } }
        }
        Note(preset.note)
        if (preset.mode == SdrMode.SPECTRUM) {
            OutlinedTextField(
                customMhz,
                { customMhz = it },
                label = { Text("Other frequency, MHz") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        val connected = status is SdrStatus.Connected
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (connected || status == SdrStatus.Connecting) {
                PrimaryButton("Stop", vm::disconnectSdr, color = Blackout.Red)
                if (connected && preset.mode == SdrMode.SPECTRUM) QuietButton("Tune", { vm.sdr.tune(frequency()) })
            } else {
                PrimaryButton("Start", ::startDriver)
                QuietButton("Network", { showNetwork = !showNetwork }, color = Blackout.TextDim)
            }
        }
        if (showNetwork && !connected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    host,
                    { host = it },
                    label = { Text("rtl_tcp host") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(2f)
                )
                OutlinedTextField(
                    port,
                    { port = it },
                    label = { Text("Port") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                )
            }
            QuietButton(
                "Connect",
                { vm.connectSdr(host.trim(), port.toIntOrNull() ?: RtlTcp.DEFAULT_PORT, preset.mode, frequency()) },
                enabled = host.isNotBlank()
            )
        }
        if (needsDriver) {
            Note("Needs the free \"SDR driver\" app", Blackout.Amber)
            QuietButton("Get SDR driver", {
                val market = Intent(Intent.ACTION_VIEW, "market://details?id=${RtlTcp.DRIVER_PACKAGE}".toUri())
                val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=${RtlTcp.DRIVER_PACKAGE}".toUri())
                try {
                    context.startActivity(market)
                } catch (_: ActivityNotFoundException) {
                    runCatching { context.startActivity(web) }
                }
            })
        }
        Text(
            when (val s = status) {
                SdrStatus.Idle -> "Not connected"
                SdrStatus.Connecting -> "Connecting…"
                is SdrStatus.Connected -> "Receiving · ${s.tuner}"
                is SdrStatus.Failed -> s.message
            },
            style = MaterialTheme.typography.bodySmall,
            color = when (status) {
                is SdrStatus.Connected -> Blackout.Green
                is SdrStatus.Failed -> Blackout.Red
                else -> Blackout.TextDim
            }
        )
    }
    spectrum?.let { SpectrumCard(it) }
    if (status is SdrStatus.Connected && preset.mode == SdrMode.ADSB) AircraftCard(aircraft, frames)
}

@Composable
private fun SpectrumCard(s: SdrSpectrum) {
    Card {
        CardTitle("%.3f MHz".format(s.centerHz / 1e6))
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val sorted = s.db.sortedArray()
            val floor = sorted[sorted.size / 4]
            val path = Path()
            s.db.forEachIndexed { k, db ->
                val x = k * size.width / (s.db.size - 1)
                val y = size.height * (1f - ((db - floor + 5f) / 45f).coerceIn(0f, 1f))
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawLine(Blackout.Line, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx())
            drawPath(path, Blackout.Text, style = Stroke(1.5.dp.toPx()))
        }
        Row {
            Note("%.2f".format((s.centerHz - s.sampleRate / 2) / 1e6))
            Spacer(Modifier.weight(1f))
            Note("MHz")
            Spacer(Modifier.weight(1f))
            Note("%.2f".format((s.centerHz + s.sampleRate / 2) / 1e6))
        }
        Note("The centre spike is the dongle itself", Blackout.TextFaint)
    }
}

@Composable
private fun AircraftCard(list: List<Aircraft>, frames: Int) {
    Card {
        CardTitle("Aircraft")
        Note("${list.size} heard · $frames messages")
        if (list.isEmpty()) Note("Listening on 1090 MHz. A window helps", Blackout.TextFaint)
        val now = System.currentTimeMillis()
        list.take(30).forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.callsign ?: a.icaoHex, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(
                            "ICAO ${a.icaoHex}",
                            a.altitudeFt?.let { "%,d ft".format(it) },
                            if (a.lat != null && a.lon != null) "%.3f, %.3f".format(a.lat, a.lon) else null
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Blackout.TextDim
                    )
                }
                Text(
                    "${(now - a.lastSeenMs) / 1000}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (abs(now - a.lastSeenMs) < 10_000) Blackout.Green else Blackout.TextDim
                )
            }
        }
    }
}
