package app.signalvision.ui.detect

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.detect.Candidate
import app.signalvision.detect.PreviewMapper
import app.signalvision.detect.ScanMode
import app.signalvision.detect.Sensitivity
import app.signalvision.detect.SpotColor
import app.signalvision.ui.startActivitySafely
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
import kotlin.math.max

@Composable
fun DetectScreen(vm: DetectViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedOnce by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
        askedOnce = true
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) launcher.launch(Manifest.permission.CAMERA)
    }

    Box(Modifier.fillMaxSize().background(Neon.Ink)) {
        if (hasPermission) {
            Scanner(vm)
        } else {
            PermissionPanel(
                askedOnce = askedOnce,
                onGrant = { launcher.launch(Manifest.permission.CAMERA) },
                onSettings = {
                    context.startActivitySafely(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                    )
                },
                modifier = Modifier.align(Alignment.Center)
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp)
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to map", tint = Neon.Cyan) }
    }
}

@Composable
private fun Scanner(vm: DetectViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current

    val analysis by vm.analysis.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val sensitivity by vm.sensitivity.collectAsStateWithLifecycle()
    val useFront by vm.useFront.collectAsStateWithLifecycle()
    val showRaw by vm.showRaw.collectAsStateWithLifecycle()
    val noFlash by vm.noFlash.collectAsStateWithLifecycle()
    var cameraError by remember { mutableStateOf<String?>(null) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(useFront) {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val fourByThree = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
        val preview = Preview.Builder().setResolutionSelector(fourByThree).build()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        val analysisUseCase = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        analysisUseCase.setAnalyzer(vm.executor, vm.analyzer)
        val selector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        provider.unbindAll()
        try {
            vm.attachCamera(provider.bindToLifecycle(lifecycleOwner, selector, preview, analysisUseCase))
            cameraError = null
        } catch (e: IllegalArgumentException) {
            vm.attachCamera(null)
            cameraError = "This camera isn't available on your phone."
        } catch (e: IllegalStateException) {
            vm.attachCamera(null)
            cameraError = "The camera couldn't start: ${e.message ?: "unknown error"}"
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            vm.attachCamera(null)
            // Synchronously, so it can't run after a re-created screen (e.g. on rotation) has bound again.
            val provider = ProcessCameraProvider.getInstance(context)
            if (provider.isDone) runCatching { provider.get().unbindAll() }
        }
    }

    // A short buzz when something new is found.
    val seenIds = remember { HashSet<Int>() }
    LaunchedEffect(analysis.candidates) {
        val fresh = analysis.candidates.any { seenIds.add(it.id) }
        if (fresh) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Overlay(analysis, mode, mirror = useFront, showRaw = showRaw)

        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 56.dp, end = 12.dp, top = 8.dp)
        ) {
            StatusBar(analysis, mode)
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp)
                .background(Neon.Panel, RoundedCornerShape(16.dp))
                .border(1.dp, Neon.Line, RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val warning = cameraError ?: if (noFlash) "This camera has no flashlight, so lens scanning won't work." else null
            if (warning != null) Text(warning, color = Neon.Magenta, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ModeChip("IR LEDS", mode == ScanMode.IR) { vm.setMode(ScanMode.IR) }
                ModeChip("LENS · BLINK", mode == ScanMode.GLINT_BLINK) { vm.setMode(ScanMode.GLINT_BLINK) }
                ModeChip("LENS · STEADY", mode == ScanMode.GLINT_STEADY) { vm.setMode(ScanMode.GLINT_STEADY) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("SENSITIVITY", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
                Sensitivity.entries.forEach { s ->
                    ModeChip(s.label.uppercase(), sensitivity == s) { vm.setSensitivity(s) }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = vm::toggleRaw) {
                    Icon(Icons.Filled.BugReport, "Show every bright spot", tint = if (showRaw) Neon.Yellow else Neon.TextDim)
                }
                IconButton(onClick = vm::switchCamera) {
                    Icon(Icons.Filled.Cameraswitch, if (useFront) "Use back camera" else "Use selfie camera", tint = Neon.Cyan)
                }
            }
            Text(tipFor(mode, useFront), style = MaterialTheme.typography.bodySmall, color = Neon.TextDim)
        }
    }
}

@Composable
private fun StatusBar(analysis: DetectViewModel.Analysis, mode: ScanMode) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Neon.Panel, RoundedCornerShape(12.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (mode == ScanMode.IR) "IR LED SCAN" else "LENS SCAN", style = HudTitle, color = Neon.Cyan)
            val found = analysis.candidates.size
            Text(
                when {
                    analysis.fps == 0f -> "STARTING CAMERA…"
                    found == 0 -> "SCANNING… NOTHING FOUND YET"
                    found == 1 -> "1 POSSIBLE CAMERA"
                    else -> "$found POSSIBLE CAMERAS"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (found > 0) Neon.Yellow else Neon.TextDim
            )
        }
        if (mode != ScanMode.IR) {
            Icon(
                Icons.Filled.FlashlightOn,
                "Flashlight",
                tint = if (analysis.torchOn) Neon.Yellow else Neon.TextDim,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.size(8.dp))
        }
        Text("%.0f FPS".format(analysis.fps), style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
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
private fun Overlay(analysis: DetectViewModel.Analysis, mode: ScanMode, mirror: Boolean, showRaw: Boolean) {
    val measurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
    Canvas(Modifier.fillMaxSize()) {
        if (analysis.bufferWidth == 0) return@Canvas
        fun map(x: Float, y: Float) = PreviewMapper.toView(
            x,
            y,
            analysis.rotation,
            analysis.bufferWidth,
            analysis.bufferHeight,
            size.width,
            size.height,
            mirror
        )
        val scale = PreviewMapper.sizeScale(analysis.rotation, analysis.bufferWidth, analysis.bufferHeight, size.width, size.height)
        if (showRaw) {
            for (s in analysis.spots) {
                val (vx, vy) = map(s.x, s.y)
                drawCircle(Neon.Cyan.copy(alpha = 0.7f), radius = 5.dp.toPx(), center = Offset(vx, vy), style = Stroke(1.5.dp.toPx()))
            }
        }
        for (c in analysis.candidates) {
            val (vx, vy) = map(c.x, c.y)
            val radius = max(22.dp.toPx(), c.size * scale * 1.5f)
            val color = if (c.confidence >= 0.8f) Neon.Magenta else Neon.Yellow
            reticle(Offset(vx, vy), radius, color)
            val label = "${labelFor(c, mode)} ${(c.confidence * 100).toInt()}%"
            val text = measurer.measure(label, labelStyle.copy(color = color))
            drawText(text, topLeft = Offset(vx - text.size.width / 2f, vy + radius + 4.dp.toPx()))
        }
    }
}

private fun DrawScope.reticle(center: Offset, radius: Float, color: Color) {
    val stroke = 2.dp.toPx()
    drawCircle(color.copy(alpha = 0.25f), radius = radius * 0.35f, center = center)
    drawCircle(color, radius = radius, center = center, style = Stroke(stroke))
    val tick = radius * 0.45f
    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
        drawLine(
            color,
            Offset(center.x + dx * (radius - tick / 2), center.y + dy * (radius - tick / 2)),
            Offset(center.x + dx * (radius + tick / 2), center.y + dy * (radius + tick / 2)),
            strokeWidth = stroke
        )
    }
}

private fun labelFor(c: Candidate, mode: ScanMode) = when {
    mode != ScanMode.IR -> "LENS?"
    c.color == SpotColor.PURPLE -> "IR"
    else -> "IR?"
}

private fun tipFor(mode: ScanMode, front: Boolean): String = when (mode) {
    ScanMode.IR ->
        "Works in the dark: night-vision cameras glow as steady purple-white dots. " +
            "Test it by pointing a TV remote at the phone and pressing a button." +
            if (front) "" else " The selfie camera often sees IR better."

    ScanMode.GLINT_BLINK ->
        "Hold the phone near eye level and sweep slowly. A lens bounces the flashlight straight back, " +
            "so its glint blinks with it. Best within a few metres."

    ScanMode.GLINT_STEADY ->
        "Flashlight stays on. Look for a tiny, sharp reflection that stays put as you move a little. " +
            "Glass and shiny objects reflect too, so check what you find."
} + " A mark is a hint, not proof."

@Composable
private fun PermissionPanel(askedOnce: Boolean, onGrant: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(24.dp)
            .background(Neon.Panel, RoundedCornerShape(16.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(16.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("CAMERA ACCESS", style = HudTitle, color = Neon.Cyan)
        Text(
            "The scanner uses your camera to spot infrared lights and lens reflections. " +
                "The picture is analysed on your phone and never recorded or uploaded.",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(onClick = onGrant, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan, contentColor = Neon.Ink)) {
            Text("Allow camera")
        }
        if (askedOnce) {
            TextButton(onClick = onSettings) { Text("Open app settings", color = Neon.Cyan) }
        }
        Spacer(Modifier.height(0.dp))
    }
}
