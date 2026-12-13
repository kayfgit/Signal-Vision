package app.signalvision.ui.detect

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Size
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CenterFocusWeak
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
import androidx.compose.ui.graphics.Shadow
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
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.common.glass
import app.signalvision.ui.startActivitySafely
import app.signalvision.ui.theme.Blackout
import kotlin.math.max

/**
 * The IR / lens scanner. [guide] replaces the mode and sensitivity controls at the bottom (the room check uses it
 * to show its own step and answers); it gets the modifier to place itself and any camera warning.
 */
@Composable
fun DetectScreen(vm: DetectViewModel, guide: (@Composable (Modifier, String?) -> Unit)? = null) {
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

    Box(Modifier.fillMaxSize().background(Blackout.Black)) {
        if (hasPermission) {
            Scanner(vm, guide)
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
            guide?.invoke(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing), "Needs camera access")
        }
    }
}

@Composable
private fun Scanner(vm: DetectViewModel, guide: (@Composable (Modifier, String?) -> Unit)?) {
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
            cameraError = "This camera isn't available"
        } catch (e: IllegalStateException) {
            vm.attachCamera(null)
            cameraError = "Camera couldn't start"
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

        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            StatusPill(analysis, mode)
        }

        if (guide != null) {
            guide(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing),
                cameraError ?: if (noFlash) "No flashlight on this camera" else null
            )
        } else {
            ScannerControls(
                warning = cameraError ?: if (noFlash) "No flashlight on this camera" else null,
                mode = mode,
                sensitivity = sensitivity,
                showRaw = showRaw,
                useFront = useFront,
                onMode = vm::setMode,
                onSensitivity = vm::setSensitivity,
                onToggleRaw = vm::toggleRaw,
                onSwitchCamera = vm::switchCamera,
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing)
            )
        }
    }
}

/** Mode, sensitivity, debug and camera switch, with a one-line tip, at the bottom of the scanner. */
@Composable
internal fun ScannerControls(
    warning: String?,
    mode: ScanMode,
    sensitivity: Sensitivity,
    showRaw: Boolean,
    useFront: Boolean,
    onMode: (ScanMode) -> Unit,
    onSensitivity: (Sensitivity) -> Unit,
    onToggleRaw: () -> Unit,
    onSwitchCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(14.dp)
            .glass(RoundedCornerShape(28.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (warning != null) Text(warning, color = Blackout.Red, style = MaterialTheme.typography.bodySmall)
        Segmented(
            listOf(ScanMode.IR, ScanMode.GLINT_BLINK, ScanMode.GLINT_STEADY),
            mode,
            {
                when (it) {
                    ScanMode.IR -> "IR"
                    ScanMode.GLINT_BLINK -> "Lens · blink"
                    ScanMode.GLINT_STEADY -> "Lens · steady"
                }
            },
            onMode,
            Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Segmented(Sensitivity.entries, sensitivity, { it.label }, onSensitivity, Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = onToggleRaw) {
                Icon(Icons.Outlined.BugReport, "Show every bright spot", tint = if (showRaw) Blackout.Amber else Blackout.TextDim)
            }
            IconButton(onClick = onSwitchCamera) {
                Icon(Icons.Outlined.Cameraswitch, if (useFront) "Use back camera" else "Use selfie camera")
            }
        }
        Text(
            tipFor(mode),
            style = MaterialTheme.typography.bodySmall,
            color = Blackout.TextDim,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
    }
}

@Composable
internal fun StatusPill(analysis: DetectViewModel.Analysis, mode: ScanMode) {
    val found = analysis.candidates.size
    Row(Modifier.glass().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(if (found > 0) Blackout.Amber else Blackout.TextDim, 7.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            when {
                analysis.fps == 0f -> "Starting camera"
                found == 0 -> "Scanning"
                mode == ScanMode.IR -> if (found == 1) "1 IR light" else "$found IR lights"
                else -> if (found == 1) "1 possible lens" else "$found possible lenses"
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (found > 0) Blackout.Text else Blackout.TextDim
        )
        if (mode != ScanMode.IR && analysis.torchOn) {
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Filled.FlashlightOn, "Flashlight on", tint = Blackout.Amber, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun Overlay(analysis: DetectViewModel.Analysis, mode: ScanMode, mirror: Boolean, showRaw: Boolean) {
    val measurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f))
    }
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
                drawCircle(Blackout.Blue.copy(alpha = 0.7f), radius = 5.dp.toPx(), center = Offset(vx, vy), style = Stroke(1.5.dp.toPx()))
            }
        }
        for (c in analysis.candidates) {
            val (vx, vy) = map(c.x, c.y)
            val radius = max(22.dp.toPx(), c.size * scale * 1.5f)
            val color = if (c.confidence >= 0.8f) Blackout.Red else Blackout.Amber
            reticle(Offset(vx, vy), radius, color)
            val label = "${labelFor(c, mode)} ${(c.confidence * 100).toInt()}%"
            val text = measurer.measure(label, labelStyle.copy(color = color))
            drawText(text, topLeft = Offset(vx - text.size.width / 2f, vy + radius + 4.dp.toPx()))
        }
    }
}

private fun DrawScope.reticle(center: Offset, radius: Float, color: Color) {
    drawCircle(color.copy(alpha = 0.18f), radius = radius, center = center)
    drawCircle(color, radius = radius, center = center, style = Stroke(1.5.dp.toPx()))
}

private fun labelFor(c: Candidate, mode: ScanMode) = when {
    mode != ScanMode.IR -> "Lens?"
    c.color == SpotColor.PURPLE -> "IR"
    else -> "IR?"
}

private fun tipFor(mode: ScanMode): String = when (mode) {
    ScanMode.IR -> "In the dark, night-vision LEDs glow purple-white"
    ScanMode.GLINT_BLINK -> "Sweep slowly. A lens blinks with the flash"
    ScanMode.GLINT_STEADY -> "Look for a tiny glint that stays put"
}

@Composable
private fun PermissionPanel(askedOnce: Boolean, onGrant: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Outlined.CenterFocusWeak, null, tint = Blackout.TextFaint, modifier = Modifier.size(40.dp))
        Text("Camera access needed", style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim)
        PrimaryButton("Allow", onGrant)
        if (askedOnce) QuietButton("Open settings", onSettings, color = Blackout.TextDim)
    }
}
