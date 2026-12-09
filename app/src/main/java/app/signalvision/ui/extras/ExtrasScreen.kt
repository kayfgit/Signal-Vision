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
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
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
            .background(Neon.Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("EXTRAS", style = HudTitle, color = Neon.Cyan)
        Text("Experimental sensors. Each one only listens.", style = MaterialTheme.typography.bodySmall, color = Neon.TextDim)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ExtraTool.entries.forEachIndexed { i, t ->
                SegmentedButton(
                    selected = tool == t,
                    onClick = { vm.select(t) },
                    shape = SegmentedButtonDefaults.itemShape(i, ExtraTool.entries.size),
                    icon = {}
                ) { Text(t.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
            }
        }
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
            .background(Neon.Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

@Composable
private fun Note(text: String, color: Color = Neon.TextDim) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)

/** Weak → strong for waterfalls: ink, cyan, yellow, magenta. */
private fun heat(t: Float): Color = when {
    t < 0.33f -> lerp(Neon.Ink, Neon.Cyan, t / 0.33f)
    t < 0.66f -> lerp(Neon.Cyan, Neon.Yellow, (t - 0.33f) / 0.33f)
    else -> lerp(Neon.Yellow, Neon.Magenta, ((t - 0.66f) / 0.34f).coerceAtMost(1f))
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
        Text("ULTRASOUND BEACONS", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
        Note(
            "Some ads, apps and shops play tones too high to hear (about 18–22 kHz) so phones nearby can pick them up and be tracked. " +
                "This listens for steady tones in that range."
        )
        if (!granted) {
            Note("Needs the microphone. Sound is analysed on the phone, a fraction of a second at a time, and never recorded or sent.")
            Button(
                onClick = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
                colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan, contentColor = Neon.Ink)
            ) { Text("ALLOW MICROPHONE") }
            return@Card
        }
        error?.let {
            Note(it, Neon.Magenta)
            OutlinedButton(onClick = vm::retryUltrasound) { Text("Try again") }
        }
        val f = frame
        if (f != null) {
            Canvas(Modifier.fillMaxWidth().height(180.dp).background(Neon.Ink, RoundedCornerShape(8.dp))) {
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
                    drawLine(Neon.Magenta, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
            }
            Row {
                Note("%.1f kHz".format(f.lowHz / 1000))
                Spacer(Modifier.weight(1f))
                Note("newest at the top")
                Spacer(Modifier.weight(1f))
                Note("%.1f kHz".format(f.highHz / 1000))
            }
            if (f.tones.isEmpty()) {
                Text("Listening · no steady tones right now", style = MaterialTheme.typography.titleSmall, color = Neon.Green)
            } else {
                Text(
                    "${f.tones.size} STEADY ${if (f.tones.size == 1) "TONE" else "TONES"} NOW",
                    style = MaterialTheme.typography.titleSmall,
                    color = Neon.Magenta,
                    fontWeight = FontWeight.Bold
                )
            }
        } else if (error == null) {
            Note("Starting the microphone…")
        }
        if (seen.isNotEmpty()) {
            Text("HEARD SINCE OPENING", style = MaterialTheme.typography.labelSmall, color = Neon.Cyan)
            val now = System.currentTimeMillis()
            seen.take(8).forEach { t ->
                Text(
                    "%.2f kHz · +%.0f dB above background · for %ds · last %ds ago".format(
                        t.frequencyHz / 1000,
                        t.snrDb,
                        (t.lastSeenMs - t.firstSeenMs) / 1000,
                        (now - t.lastSeenMs) / 1000
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            TextButton(onClick = vm::clearUltrasound) { Text("Clear") }
        }
        Note(
            "A steady tone isn't proof of tracking: some chargers, screens and alarm sensors whine up here too. " +
                "Many phone microphones also barely hear above 20 kHz, so a quiet result doesn't prove there's nothing."
        )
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
        Text("MAGNETIC FIELD · LOW RELIABILITY", style = MaterialTheme.typography.labelMedium, color = Neon.Yellow)
        if (!MagnetMonitor.available(context)) {
            Note("This phone has no magnetometer.")
            return@Card
        }
        Note(
            "Sweep the phone slowly over a spot. Magnets, speakers and motors push the field up; so do steel furniture, rebar " +
                "and the phone's own case. A spike is a reason to look closer, not a find."
        )
        val reading = r
        if (reading == null) {
            Note("Starting…")
            return@Card
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "%.0f".format(reading.microTesla),
                style = MaterialTheme.typography.displaySmall,
                color = if (reading.spike) Neon.Magenta else Neon.Cyan
            )
            Spacer(Modifier.width(6.dp))
            Text("µT", style = MaterialTheme.typography.titleMedium, color = Neon.TextDim)
            Spacer(Modifier.weight(1f))
            Text(
                "%+.0f µT vs background".format(reading.delta),
                style = MaterialTheme.typography.titleSmall,
                color = if (reading.spike) Neon.Magenta else Neon.TextDim
            )
        }
        if (reading.spike) Text("BIG CHANGE HERE", style = MaterialTheme.typography.labelMedium, color = Neon.Magenta)
        Canvas(Modifier.fillMaxWidth().height(120.dp).background(Neon.Ink, RoundedCornerShape(8.dp))) {
            if (history.size < 2) return@Canvas
            val lo = minOf(history.min(), reading.baseline - 20f)
            val hi = maxOf(history.max(), reading.baseline + 20f)
            fun y(v: Float) = size.height * (1f - (v - lo) / (hi - lo))
            drawLine(Neon.TextDim.copy(alpha = 0.5f), Offset(0f, y(reading.baseline)), Offset(size.width, y(reading.baseline)), 1.dp.toPx())
            val path = Path()
            history.forEachIndexed { i, v ->
                val x = i * size.width / (history.size - 1)
                if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
            }
            drawPath(path, Neon.Cyan, style = Stroke(2.dp.toPx()))
        }
        Note("Earth's own field is about 25–65 µT depending on where you are. The grey line is the background.")
        OutlinedButton(onClick = vm::resetMagnet) { Text("Reset background") }
    }
}

// ---------------------------------------------------------------- UWB

@Composable
private fun UwbPanel() {
    val context = LocalContext.current
    val has = remember { UwbSupport.has(context) }
    Card {
        Text("ULTRA-WIDEBAND (UWB)", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
        Text(
            if (has) "This phone has UWB." else "This phone doesn't have UWB.",
            style = MaterialTheme.typography.titleMedium,
            color = if (has) Neon.Green else Neon.TextDim
        )
        Note(
            "UWB measures distance and direction to a device very precisely, but Android only lets apps range with a device " +
                "that has been paired and agreed to it (a tracker's own app, a car key). So no app can scan for unknown UWB " +
                "devices around you, and this one doesn't try."
        )
        Note(
            "Item trackers (AirTag, SmartTag, Tile) also send Bluetooth, which you can see in the Signals tab. Android's own " +
                "\"unknown tracker alerts\" (Settings › Safety & emergency) can warn you if one travels with you."
        )
    }
}

// ---------------------------------------------------------------- SDR

private class Preset(val label: String, val hz: Long, val mode: SdrMode, val note: String)

private val presets = listOf(
    Preset(
        "Aircraft · 1090",
        SdrClient.ADSB_HZ,
        SdrMode.ADSB,
        "ADS-B: aircraft broadcast their callsign, altitude and position in the clear."
    ),
    Preset("433.92 MHz", 433_920_000L, SdrMode.SPECTRUM, "Remotes, doorbells, weather and tyre sensors, cheap alarms: short bursts."),
    Preset("868 MHz", 868_000_000L, SdrMode.SPECTRUM, "Europe: LoRa, smart meters, alarm systems. LoRa shows as wide sweeping bursts."),
    Preset(
        "915 MHz",
        915_000_000L,
        SdrMode.SPECTRUM,
        "Americas/Australia: LoRa, ISM sensors. Brazil's LoRa band is also here (915–928 MHz)."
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
        Text("SOFTWARE-DEFINED RADIO", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
        Note(
            "With an RTL-SDR USB dongle on a USB-OTG cable and the free \"SDR driver\" app, this receives radio from 24 MHz to " +
                "1.7 GHz. Receive only: an RTL-SDR can't transmit."
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEachIndexed { i, p ->
                FilterChip(selected = i == presetIndex, onClick = { presetIndex = i }, label = { Text(p.label) })
            }
        }
        Note(preset.note)
        if (preset.mode == SdrMode.SPECTRUM) {
            OutlinedTextField(
                customMhz,
                { customMhz = it },
                label = { Text("Or another frequency, MHz (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        val connected = status is SdrStatus.Connected
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (connected || status == SdrStatus.Connecting) {
                Button(
                    onClick = vm::disconnectSdr,
                    colors = ButtonDefaults.buttonColors(containerColor = Neon.Magenta, contentColor = Neon.Ink)
                ) { Text("Stop") }
                if (connected && preset.mode == SdrMode.SPECTRUM) {
                    OutlinedButton(onClick = { vm.sdr.tune(frequency()) }) { Text("Tune") }
                }
            } else {
                Button(onClick = ::startDriver, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan, contentColor = Neon.Ink)) {
                    Text("Start (USB dongle)")
                }
                TextButton(onClick = { showNetwork = !showNetwork }) { Text("rtl_tcp on network") }
            }
        }
        if (showNetwork && !connected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(host, { host = it }, label = { Text("Host") }, singleLine = true, modifier = Modifier.weight(2f))
                OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedButton(
                onClick = { vm.connectSdr(host.trim(), port.toIntOrNull() ?: RtlTcp.DEFAULT_PORT, preset.mode, frequency()) },
                enabled = host.isNotBlank()
            ) { Text("Connect") }
            Note("For rtl_tcp running on a computer or Raspberry Pi on your own network (e.g. rtl_tcp -a 0.0.0.0).")
        }
        if (needsDriver) {
            Note("The \"SDR driver\" app isn't installed. It talks to the USB dongle for this app.", Neon.Yellow)
            OutlinedButton(onClick = {
                val market = Intent(Intent.ACTION_VIEW, "market://details?id=${RtlTcp.DRIVER_PACKAGE}".toUri())
                val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=${RtlTcp.DRIVER_PACKAGE}".toUri())
                try {
                    context.startActivity(market)
                } catch (_: ActivityNotFoundException) {
                    runCatching { context.startActivity(web) }
                }
            }) { Text("Get SDR driver") }
        }
        Text(
            when (val s = status) {
                SdrStatus.Idle -> "Not connected"
                SdrStatus.Connecting -> "Connecting…"
                is SdrStatus.Connected -> "Receiving · ${s.tuner}"
                is SdrStatus.Failed -> s.message
            },
            style = MaterialTheme.typography.labelMedium,
            color = when (status) {
                is SdrStatus.Connected -> Neon.Green
                is SdrStatus.Failed -> Neon.Magenta
                else -> Neon.TextDim
            }
        )
    }
    spectrum?.let { SpectrumCard(it) }
    if (status is SdrStatus.Connected && preset.mode == SdrMode.ADSB) AircraftCard(aircraft, frames)
}

@Composable
private fun SpectrumCard(s: SdrSpectrum) {
    Card {
        Text(
            "SPECTRUM · %.3f MHz ± %.1f MHz".format(s.centerHz / 1e6, s.sampleRate / 2e6),
            style = MaterialTheme.typography.labelMedium,
            color = Neon.Cyan
        )
        Canvas(Modifier.fillMaxWidth().height(160.dp).background(Neon.Ink, RoundedCornerShape(8.dp))) {
            val sorted = s.db.sortedArray()
            val floor = sorted[sorted.size / 4]
            val path = Path()
            s.db.forEachIndexed { k, db ->
                val x = k * size.width / (s.db.size - 1)
                val y = size.height * (1f - ((db - floor + 5f) / 45f).coerceIn(0f, 1f))
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Neon.Cyan, style = Stroke(1.5.dp.toPx()))
            drawLine(Neon.TextDim.copy(alpha = 0.4f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx())
        }
        Row {
            Note("%.2f".format((s.centerHz - s.sampleRate / 2) / 1e6))
            Spacer(Modifier.weight(1f))
            Note("MHz")
            Spacer(Modifier.weight(1f))
            Note("%.2f".format((s.centerHz + s.sampleRate / 2) / 1e6))
        }
        Note("The spike in the middle is usually the dongle itself (DC offset), not a signal.")
    }
}

@Composable
private fun AircraftCard(list: List<Aircraft>, frames: Int) {
    Card {
        Text("AIRCRAFT · ${list.size} heard · $frames messages", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
        if (list.isEmpty()) {
            Note(
                "Listening on 1090 MHz. Aircraft show up within a minute if any are in range; a window or outdoors helps a lot, and the dongle's small antenna reaches tens of km at best."
            )
        }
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
                        color = Neon.TextDim
                    )
                }
                Text(
                    "${(now - a.lastSeenMs) / 1000}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (abs(now - a.lastSeenMs) <
                        10_000
                    ) {
                        Neon.Green
                    } else {
                        Neon.TextDim
                    }
                )
            }
        }
    }
}
