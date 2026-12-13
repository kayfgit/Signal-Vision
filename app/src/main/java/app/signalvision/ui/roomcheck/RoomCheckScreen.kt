package app.signalvision.ui.roomcheck

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.detect.ScanMode
import app.signalvision.roomcheck.Answer
import app.signalvision.roomcheck.Finding
import app.signalvision.roomcheck.RadioSweep
import app.signalvision.roomcheck.Report
import app.signalvision.roomcheck.RoomCheck
import app.signalvision.roomcheck.Severity
import app.signalvision.roomcheck.Step
import app.signalvision.roomcheck.Verdict
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.Notice
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.SectionLabel
import app.signalvision.ui.common.glass
import app.signalvision.ui.detect.DetectScreen
import app.signalvision.ui.detect.DetectViewModel
import app.signalvision.ui.signals.BannerInfo
import app.signalvision.ui.signals.Fix
import app.signalvision.ui.signals.banners
import app.signalvision.ui.signals.scanPermissions
import app.signalvision.ui.startActivitySafely
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric

/** How many steps you go through (radio, lens, night vision). */
private const val STEPS = 3

/**
 * The guided room check, full screen over the tabs. [onOpenSignal] leaves it to open the finder on a signal it
 * found.
 */
@Composable
fun RoomCheckScreen(vm: RoomCheckViewModel, detectVm: DetectViewModel, onClose: () -> Unit, onOpenSignal: (String) -> Unit) {
    BackHandler(onBack = onClose)
    val step by vm.step.collectAsStateWithLifecycle()
    when (step) {
        Step.INTRO -> Page(onClose) { IntroContent(onStart = vm::start) }

        Step.RADIO -> RadioStep(vm, onClose)

        Step.LENS, Step.IR -> OpticalStep(step, detectVm, onAnswer = vm::answer, onClose = onClose)

        Step.RESULT -> {
            val report by vm.report.collectAsStateWithLifecycle()
            val context = LocalContext.current
            report?.let { r ->
                Page(onClose) {
                    ResultContent(
                        r,
                        vm.reportTime,
                        onOpenSignal = onOpenSignal,
                        onShare = {
                            vm.shareText()?.let { text ->
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                context.startActivitySafely(Intent.createChooser(send, "Share room check"))
                            }
                        },
                        onAgain = vm::again,
                        onDone = onClose
                    )
                }
            }
        }
    }
}

/** Black page with a close button at the top. */
@Composable
internal fun Page(onClose: () -> Unit, label: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Blackout.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp)
    ) {
        TopRow(label, onClose)
        content()
    }
}

@Composable
private fun TopRow(label: String?, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose, modifier = Modifier.padding(start = 0.dp)) {
            Icon(Icons.Outlined.Close, "Close room check", tint = Blackout.TextDim)
        }
        Spacer(Modifier.weight(1f))
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Blackout.TextDim, modifier = Modifier.padding(end = 12.dp))
        }
    }
}

@Composable
internal fun ColumnScope.IntroContent(onStart: () -> Unit) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
        Text("Room check", style = MaterialTheme.typography.headlineMedium)
        Text("About 2 minutes", style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim)
        Spacer(Modifier.height(28.dp))
        IntroRow(Icons.Outlined.Sensors, "Listen", "Walk around for 40 seconds while it listens for camera signals and trackers.")
        IntroRow(Icons.Outlined.CenterFocusWeak, "Look for lenses", "Sweep the camera over the room. A lens shines back at the flash.")
        IntroRow(Icons.Outlined.NightsStay, "Look in the dark", "Lights off: night-vision cameras glow with small purple-white dots.")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
            Icon(Icons.Outlined.Lock, null, tint = Blackout.TextFaint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Only listens. Nothing is recorded or leaves this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = Blackout.TextDim
            )
        }
    }
    PrimaryButton("Start", onStart, Modifier.fillMaxWidth().padding(vertical = 16.dp))
}

@Composable
private fun IntroRow(icon: ImageVector, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).background(Blackout.Surface, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Blackout.Text, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = Blackout.TextDim)
        }
    }
}

@Composable
private fun RadioStep(vm: RoomCheckViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedOnce = true
        vm.pauseRadio()
        vm.resumeRadio()
    }
    fun allGranted() = scanPermissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    LaunchedEffect(Unit) { if (!allGranted()) launcher.launch(scanPermissions) }

    // Listen only while on screen; the clock stops too.
    LifecycleResumeEffect(Unit) {
        vm.resumeRadio()
        onPauseOrDispose { vm.pauseRadio() }
    }
    val radio by vm.radio.collectAsStateWithLifecycle()
    val wifi by vm.wifiState.collectAsStateWithLifecycle()
    val ble by vm.bleState.collectAsStateWithLifecycle()

    Page(onClose, label = "1 of $STEPS") {
        RadioContent(
            radio,
            banners(wifi, ble),
            onFix = { fix ->
                when (fix) {
                    Fix.PERMISSION -> if (askedOnce && !allGranted()) {
                        context.startActivitySafely(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                        )
                    } else {
                        launcher.launch(scanPermissions)
                    }

                    Fix.LOCATION -> context.startActivitySafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

                    Fix.BLUETOOTH -> context.startActivitySafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

                    Fix.WIFI -> context.startActivitySafely(Intent(Settings.ACTION_WIFI_SETTINGS))

                    Fix.RETRY -> {
                        vm.pauseRadio()
                        vm.resumeRadio()
                    }

                    Fix.NONE -> Unit
                }
            },
            onDone = { vm.finishRadio() },
            onSkip = { vm.finishRadio(skipped = true) }
        )
    }
}

@Composable
internal fun ColumnScope.RadioContent(
    radio: RoomCheckViewModel.RadioState,
    banners: List<BannerInfo>,
    onFix: (Fix) -> Unit,
    onDone: () -> Unit,
    onSkip: () -> Unit
) {
    Text("Listening", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Walk slowly around the room, holding the phone out in front of you.",
        style = MaterialTheme.typography.bodyMedium,
        color = Blackout.TextDim
    )
    banners.forEach { b ->
        Notice(
            b.text,
            Modifier.padding(top = 8.dp),
            color = if (b.fix ==
                Fix.NONE
            ) {
                Blackout.TextDim
            } else {
                Blackout.Amber
            },
            action = b.action
        ) {
            onFix(b.fix)
        }
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val progress = (radio.elapsedMs.toFloat() / RadioSweep.DURATION_MS).coerceIn(0f, 1f)
        Canvas(Modifier.size(220.dp)) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(Blackout.Line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(
                Blackout.Accent,
                -90f,
                360f * progress,
                false,
                Offset(inset, inset),
                arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${radio.heard}", style = MaterialTheme.typography.displayMedium.merge(Numeric))
            Text(
                if (radio.heard ==
                    1
                ) {
                    "signal heard"
                } else {
                    "signals heard"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Blackout.TextDim
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Stat("Camera-like", radio.cameraLike, if (radio.cameraLike > 0) Blackout.Red else Blackout.TextFaint, Modifier.weight(1f))
        Stat("Trackers", radio.trackers, if (radio.trackers > 0) Blackout.Amber else Blackout.TextFaint, Modifier.weight(1f))
    }
    val left = ((RadioSweep.DURATION_MS - radio.elapsedMs).coerceAtLeast(0) + 999) / 1000
    val canFinish = radio.elapsedMs >= RadioSweep.MIN_DURATION_MS
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        QuietButton("Skip", onSkip, color = Blackout.TextDim)
        Spacer(Modifier.weight(1f))
        PrimaryButton(if (canFinish) "Done · ${left}s left" else "${left}s left", onDone, enabled = canFinish)
    }
}

@Composable
private fun Stat(label: String, value: Int, dot: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Blackout.Surface, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(dot, 8.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim, modifier = Modifier.weight(1f))
        Text("$value", style = MaterialTheme.typography.titleLarge.merge(Numeric))
    }
}

@Composable
private fun OpticalStep(step: Step, detectVm: DetectViewModel, onAnswer: (Answer) -> Unit, onClose: () -> Unit) {
    val mode = if (step == Step.LENS) ScanMode.GLINT_BLINK else ScanMode.IR
    // Put the IR / Lens tab back the way you left it.
    DisposableEffect(Unit) {
        val before = detectVm.mode.value
        onDispose { detectVm.setMode(before) }
    }
    LaunchedEffect(mode) { detectVm.setMode(mode) }
    val analysis by detectVm.analysis.collectAsStateWithLifecycle()
    DetectScreen(detectVm) { modifier, warning ->
        OpticalGuide(
            step,
            marked = analysis.candidates.size,
            warning = warning,
            onAnswer = onAnswer,
            onClose = onClose,
            onSwitchCamera = if (step == Step.IR) detectVm::switchCamera else null,
            modifier = modifier
        )
    }
}

/** The step's card at the bottom of the camera picture. */
@Composable
internal fun OpticalGuide(
    step: Step,
    marked: Int,
    warning: String?,
    onAnswer: (Answer) -> Unit,
    onClose: () -> Unit,
    onSwitchCamera: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val lens = step == Step.LENS
    Column(
        modifier
            .fillMaxWidth()
            .padding(14.dp)
            .glass(RoundedCornerShape(28.dp))
            .padding(start = 18.dp, end = 10.dp, top = 6.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (lens) "2 of $STEPS · Look for lenses" else "3 of $STEPS · Look in the dark",
                style = MaterialTheme.typography.labelMedium,
                color = Blackout.TextDim,
                modifier = Modifier.weight(1f)
            )
            if (onSwitchCamera != null) {
                IconButton(onClick = onSwitchCamera) { Icon(Icons.Outlined.Cameraswitch, "Switch camera", tint = Blackout.TextDim) }
            }
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Close room check", tint = Blackout.TextDim) }
        }
        Text(
            if (lens) {
                "Sweep slowly over anything facing the bed, shower or sofa. A lens shines back as a tiny dot that blinks with the flash."
            } else {
                "Turn the lights off and look around. Night-vision cameras glow with small purple-white dots."
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(end = 8.dp)
        )
        Text(
            if (lens) {
                "Smoke alarms · clocks · chargers · TV boxes · vents · frames · plants"
            } else {
                "The selfie camera often sees them better"
            },
            style = MaterialTheme.typography.bodySmall,
            color = Blackout.TextDim,
            modifier = Modifier.padding(top = 6.dp, end = 8.dp)
        )
        if (marked > 0) {
            Text(
                "Rings are hints, and most are harmless reflections: look at each one up close.",
                style = MaterialTheme.typography.bodySmall,
                color = Blackout.Amber,
                modifier = Modifier.padding(top = 6.dp, end = 8.dp)
            )
        }
        if (warning != null) {
            Text(warning, style = MaterialTheme.typography.bodySmall, color = Blackout.Red, modifier = Modifier.padding(top = 6.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            QuietButton("Skip", { onAnswer(Answer.SKIPPED) }, color = Blackout.TextDim)
            Spacer(Modifier.weight(1f))
            QuietButton("I saw one", { onAnswer(Answer.SAW_SOMETHING) }, color = Blackout.Red)
            Spacer(Modifier.width(4.dp))
            PrimaryButton("Nothing", { onAnswer(Answer.NOTHING) })
        }
    }
}

@Composable
internal fun ColumnScope.ResultContent(
    report: Report,
    time: String,
    onOpenSignal: (String) -> Unit,
    onShare: () -> Unit,
    onAgain: () -> Unit,
    onDone: () -> Unit
) {
    val (icon, color) = when (report.verdict) {
        Verdict.LOOK_CLOSER -> Icons.Outlined.ErrorOutline to Blackout.Red
        Verdict.WORTH_A_LOOK -> Icons.Outlined.HelpOutline to Blackout.Amber
        Verdict.NOTHING_FOUND -> Icons.Outlined.CheckCircle to Blackout.Green
        Verdict.INCOMPLETE -> Icons.Outlined.RemoveCircleOutline to Blackout.TextDim
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Icon(icon, null, tint = color, modifier = Modifier.padding(top = 8.dp).size(44.dp))
        Spacer(Modifier.height(12.dp))
        Text(report.verdict.headline, style = MaterialTheme.typography.headlineMedium)
        Text(RoomCheck.summary(report), style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim)
        if (time.isNotEmpty()) Text(time, style = MaterialTheme.typography.bodySmall, color = Blackout.TextFaint)

        if (report.findings.isNotEmpty()) {
            SectionLabel("Found", Modifier.padding(top = 8.dp))
            Column(Modifier.background(Blackout.Surface, RoundedCornerShape(16.dp)).padding(vertical = 4.dp)) {
                report.findings.forEach { FindingRow(it, onOpenSignal) }
            }
        }

        SectionLabel("Steps", Modifier.padding(top = 8.dp))
        report.steps.forEach { s ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(if (s.done) Blackout.Text else Blackout.TextFaint, 6.dp)
                Spacer(Modifier.width(12.dp))
                Text(s.text, style = MaterialTheme.typography.bodySmall, color = if (s.done) Blackout.Text else Blackout.TextDim)
            }
        }

        SectionLabel("What a phone can't see", Modifier.padding(top = 8.dp))
        RoomCheck.limits.forEach { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = Blackout.TextDim,
                modifier = Modifier.padding(vertical = 3.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        QuietButton("Again", onAgain, color = Blackout.TextDim)
        QuietButton("Share", onShare)
        Spacer(Modifier.weight(1f))
        PrimaryButton("Done", onDone)
    }
}

@Composable
private fun FindingRow(f: Finding, onOpenSignal: (String) -> Unit) {
    val color = when (f.severity) {
        Severity.LOOK -> Blackout.Red
        Severity.CHECK -> Blackout.Amber
        Severity.INFO -> Blackout.TextDim
    }
    val id = f.signalId
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (id != null) Modifier.clickable(role = Role.Button) { onOpenSignal(id) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(color, 8.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(f.title, style = MaterialTheme.typography.bodyLarge)
            Text(f.detail, style = MaterialTheme.typography.bodySmall, color = Blackout.TextDim)
        }
        if (id != null) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Find it", tint = Blackout.TextDim, modifier = Modifier.size(18.dp))
        }
    }
}

/** Shown in the Signals header: opens the room check. */
@Composable
fun RoomCheckChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Blackout.Surface, RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.CenterFocusWeak, null, tint = Blackout.Text, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text("Room check", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}
