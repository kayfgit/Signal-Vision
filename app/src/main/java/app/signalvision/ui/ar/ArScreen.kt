package app.signalvision.ui.ar

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.signals.Finder
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.signals.scanPermissions
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import kotlin.math.cos
import kotlin.math.sin

/** Weak → strong, like most Wi-Fi heatmaps: red, yellow, green. */
internal fun heatColor(strength: Float): Color = if (strength < 0.5f) {
    lerp(Neon.Magenta, Neon.Yellow, strength * 2f)
} else {
    lerp(Neon.Yellow, Neon.Green, (strength - 0.5f) * 2f)
}

/** Outcome of trying to start ARCore. */
private sealed interface ArStart {
    data class Ready(val session: Session) : ArStart
    data object InstallRequested : ArStart
    data class Failed(val message: String) : ArStart
}

private fun startAr(activity: Activity, userRequestedInstall: Boolean): ArStart = try {
    when (ArCoreApk.getInstance().requestInstall(activity, userRequestedInstall)) {
        ArCoreApk.InstallStatus.INSTALL_REQUESTED -> ArStart.InstallRequested

        else -> {
            val session = Session(activity)
            session.configure(
                Config(session).apply {
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    focusMode = Config.FocusMode.AUTO
                    // Only the phone's motion is needed: no planes, light or depth (saves battery).
                    planeFindingMode = Config.PlaneFindingMode.DISABLED
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                }
            )
            ArStart.Ready(session)
        }
    }
} catch (_: UnavailableUserDeclinedInstallationException) {
    ArStart.Failed("The AR view needs Google Play Services for AR. Open this tab again to install it.")
} catch (_: UnavailableDeviceNotCompatibleException) {
    ArStart.Failed("This phone doesn't support ARCore, so the AR view isn't available. The signal list and finder still work.")
} catch (_: UnavailableArcoreNotInstalledException) {
    ArStart.Failed("Google Play Services for AR isn't installed.")
} catch (_: UnavailableApkTooOldException) {
    ArStart.Failed("Please update Google Play Services for AR in the Play Store.")
} catch (_: UnavailableSdkTooOldException) {
    ArStart.Failed("This version of the app is too old for your ARCore. Please update the app.")
} catch (e: Exception) {
    ArStart.Failed("AR couldn't start: ${e.message ?: e.javaClass.simpleName}")
}

@Composable
fun ArScreen(signals: SignalsViewModel) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var hasCamera by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasCamera = granted(Manifest.permission.CAMERA)
    }
    LaunchedEffect(Unit) {
        val missing = (arrayOf(Manifest.permission.CAMERA) + scanPermissions).filterNot(::granted)
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }

    val state = remember { ArState(signals::latest) }
    val renderer = remember { ArRenderer({ ContextCompat.getDisplayOrDefault(context) }, state::onFrame) }
    val glView = remember {
        GLSurfaceView(context).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }
    var session by remember { mutableStateOf<Session?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var installRequested by remember { mutableStateOf(false) }

    // ARCore and scanning run only while this tab is visible.
    LifecycleResumeEffect(hasCamera) {
        if (hasCamera && activity != null && error == null && session == null) {
            when (val r = startAr(activity, userRequestedInstall = !installRequested)) {
                is ArStart.Ready -> session = r.session

                ArStart.InstallRequested -> installRequested = true

                // Play Store opens; we retry on resume
                is ArStart.Failed -> error = r.message
            }
        }
        session?.let { s ->
            try {
                s.resume()
                state.clear()
                renderer.session = s
                glView.onResume()
            } catch (_: CameraNotAvailableException) {
                error = "The camera is busy in another app."
            } catch (_: SecurityException) {
                hasCamera = false
            }
        }
        signals.start()
        onPauseOrDispose {
            glView.onPause()
            session?.pause()
            signals.stop()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            renderer.session = null
            session?.close()
        }
    }

    val sources by signals.sources.collectAsStateWithLifecycle()
    val targetId by state.targetId.collectAsStateWithLifecycle()
    val selectedInFinder by signals.selectedId.collectAsStateWithLifecycle()
    // Start with the connected network (fast updates), or whatever the finder was tracking.
    LaunchedEffect(sources.isNotEmpty()) {
        if (state.targetId.value == null) {
            state.setTarget(selectedInFinder ?: sources.firstOrNull { it.connected }?.id)
        }
    }
    val target = sources.find { it.id == targetId }
    var picking by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Neon.Ink)) {
        when {
            !hasCamera -> Message(
                "The AR view shows signal strength in the room through the camera. It needs camera access. " +
                    "Nothing is recorded.",
                "ALLOW CAMERA"
            ) { launcher.launch(arrayOf(Manifest.permission.CAMERA)) }

            error != null -> Message(error!!, null) {}

            else -> {
                AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())
                ArOverlayLayer(state)
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TargetBar(target, targetId != null, onPick = { picking = true }, onClear = state::clear)
        }

        if (hasCamera && error == null) {
            Legend(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), state, target)
        }
    }

    if (picking) {
        TargetPicker(sources, targetId, onDismiss = { picking = false }) {
            state.setTarget(it)
            picking = false
        }
    }
}

@Composable
private fun TargetBar(target: SignalSource?, hasTarget: Boolean, onPick: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Neon.Panel, RoundedCornerShape(12.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onPick)
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("AR VIEW", style = HudTitle, color = Neon.Cyan)
            Text(
                when {
                    target != null -> "${if (target.kind == SignalKind.WIFI) "WI-FI" else "BLUETOOTH"} · ${label(target)} · " +
                        "${target.smoothedRssi.toInt()} dBm"

                    hasTarget -> "SIGNAL NOT HEARD RIGHT NOW"

                    else -> "TAP TO PICK A SIGNAL TO SEE"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (target != null) Neon.Yellow else Neon.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onClear) { Icon(Icons.Filled.DeleteSweep, "Clear the orbs", tint = Neon.TextDim) }
        IconButton(onClick = onPick) { Icon(Icons.Filled.SwapHoriz, "Pick another signal", tint = Neon.Cyan) }
    }
}

private fun label(s: SignalSource) = s.name ?: if (s.kind == SignalKind.WIFI) "Hidden network" else "Unnamed device"

@Composable
private fun ArOverlayLayer(state: ArState) {
    val overlay by state.overlay.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
    val pulse by rememberInfiniteTransition(label = "peak").animateFloat(
        initialValue = 0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse"
    )
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            for (o in overlay.orbs) {
                val c = heatColor(o.strength)
                val centre = Offset(o.x, o.y)
                val glow = o.radius * 1.6f
                drawCircle(
                    Brush.radialGradient(listOf(c.copy(alpha = 0.95f), c.copy(alpha = 0.35f), Color.Transparent), centre, glow),
                    radius = glow,
                    center = centre
                )
                // A small highlight so orbs read as spheres.
                val shine = Offset(o.x - o.radius * 0.3f, o.y - o.radius * 0.3f)
                drawCircle(Color.White.copy(alpha = 0.5f), radius = o.radius * 0.25f, center = shine)
            }
            overlay.peak?.let { p ->
                val c = Neon.Green
                val text = "SIGNAL PEAK · ${p.rssi} dBm · ${"%.1f".format(p.distanceMeters)} m"
                if (p.onScreen) {
                    val r = 34.dp.toPx() * pulse
                    drawCircle(c, radius = r, center = Offset(p.x, p.y), style = Stroke(3.dp.toPx()))
                    drawCircle(c.copy(alpha = 0.25f), radius = r * 0.5f, center = Offset(p.x, p.y))
                    val t = measurer.measure(text, labelStyle.copy(color = c))
                    drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y + r + 6.dp.toPx()))
                } else {
                    // Arrow at the screen edge pointing to the peak.
                    val len = 26.dp.toPx()
                    rotate(Math.toDegrees(p.angle.toDouble()).toFloat(), Offset(p.x, p.y)) {
                        val path = Path().apply {
                            moveTo(p.x + len, p.y)
                            lineTo(p.x - len * 0.6f, p.y - len * 0.7f)
                            lineTo(p.x - len * 0.6f, p.y + len * 0.7f)
                            close()
                        }
                        drawPath(path, c.copy(alpha = pulse))
                    }
                    val t = measurer.measure("PEAK ${"%.1f".format(p.distanceMeters)} m", labelStyle.copy(color = c))
                    val back = 44.dp.toPx()
                    val lx = (p.x - cos(p.angle) * back - t.size.width / 2f).coerceIn(4f, size.width - t.size.width - 4f)
                    val ly = (p.y - sin(p.angle) * back - t.size.height / 2f).coerceIn(4f, size.height - t.size.height - 4f)
                    drawText(t, topLeft = Offset(lx, ly))
                }
            }
            // Centre reticle with the live reading.
            val centre = Offset(size.width / 2f, size.height / 2f)
            val live = overlay.live
            val liveColor = if (live == null) Neon.TextDim else heatColor(Finder.strength(live.rssi.toFloat()))
            drawCircle(liveColor, radius = 18.dp.toPx(), center = centre, style = Stroke(2.dp.toPx()))
            drawCircle(liveColor, radius = 3.dp.toPx(), center = centre)
            if (live != null) {
                val t = measurer.measure("${live.rssi} dBm", labelStyle.copy(color = liveColor))
                drawText(t, topLeft = Offset(centre.x - t.size.width / 2f, centre.y + 24.dp.toPx()))
            }
        }
        overlay.hint?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 140.dp)
                    .background(Neon.Panel, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun Legend(modifier: Modifier, state: ArState, target: SignalSource?) {
    val overlay by state.overlay.collectAsStateWithLifecycle()
    Column(
        modifier
            .fillMaxWidth()
            .background(Neon.Panel, RoundedCornerShape(12.dp))
            .border(1.dp, Neon.Line, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("WEAK", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(8.dp)
                    .background(Brush.horizontalGradient(listOf(heatColor(0f), heatColor(0.5f), heatColor(1f))), RoundedCornerShape(4.dp))
            )
            Spacer(Modifier.width(8.dp))
            Text("STRONG", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
        }
        Text(
            when {
                target == null -> "Pick a signal at the top. Your own Wi-Fi network updates fastest; Bluetooth devices update often too."

                overlay.orbCount == 0 -> "Walk slowly with the phone pointed ahead. Each reading leaves a coloured orb in the room."

                overlay.peak == null ->
                    "${overlay.orbCount} readings. Keep walking around the area (at least a couple of metres) " +
                        "to find where it peaks."

                else ->
                    "${overlay.orbCount} readings. The green ring marks where the signal was strongest so far: " +
                        "walk around it, not just towards it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = Neon.TextDim
        )
        if (target != null && target.kind == SignalKind.WIFI && !target.connected) {
            Text(
                "Networks you aren't connected to only update every few scans (Android limits Wi-Fi scans).",
                style = MaterialTheme.typography.bodySmall,
                color = Neon.Yellow
            )
        }
    }
}

@Composable
private fun Message(text: String, action: String?, onAction: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .background(Neon.Panel, RoundedCornerShape(16.dp))
                .border(1.dp, Neon.Line, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (action != null) {
                Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan, contentColor = Neon.Ink)) {
                    Text(action)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TargetPicker(sources: List<SignalSource>, current: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Neon.PanelSolid) {
        Text("SIGNAL TO SHOW", style = HudTitle, color = Neon.Cyan, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        // Connected network first (fastest updates), then Bluetooth (frequent), then other Wi-Fi.
        val ordered = sources.sortedWith(
            compareByDescending<SignalSource> { it.connected }
                .thenBy { if (it.kind == SignalKind.BLE) 0 else 1 }
                .thenByDescending { it.smoothedRssi }
        )
        LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
            items(ordered, key = { it.id }) { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(s.id) }
                        .background(if (s.id == current) Neon.Cyan.copy(alpha = 0.12f) else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (s.kind == SignalKind.WIFI) Icons.Filled.Wifi else Icons.Filled.Bluetooth,
                        null,
                        tint = heatColor(Finder.strength(s.smoothedRssi)),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(label(s), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                if (s.connected) "connected · fast updates" else null,
                                if (s.kind == SignalKind.WIFI && !s.connected) "slow updates" else null,
                                s.vendor?.name
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = Neon.TextDim
                        )
                    }
                    Text("${s.smoothedRssi.toInt()} dBm", style = MaterialTheme.typography.labelSmall, color = Neon.TextDim)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
