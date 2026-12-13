package app.signalvision.ui.ar

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.data.Camera
import app.signalvision.data.CameraKind
import app.signalvision.data.Compass
import app.signalvision.data.Geo
import app.signalvision.data.LocationTracker
import app.signalvision.data.MotionPose
import app.signalvision.data.RttRanger
import app.signalvision.locate.Move
import app.signalvision.signals.CellMonitor
import app.signalvision.signals.CellReading
import app.signalvision.signals.Cells
import app.signalvision.signals.Finder
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.label
import app.signalvision.ui.MapViewModel
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.RoundButton
import app.signalvision.ui.common.Segmented
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.common.SwitchRow
import app.signalvision.ui.common.glass
import app.signalvision.ui.locate.ArMode
import app.signalvision.ui.locate.LocateOverlay
import app.signalvision.ui.locate.LocateState
import app.signalvision.ui.locate.LocateUi
import app.signalvision.ui.log.EstimatedSource
import app.signalvision.ui.log.SignalLogViewModel
import app.signalvision.ui.log.logLabel
import app.signalvision.ui.signals.RenameSheet
import app.signalvision.ui.signals.SignalsViewModel
import app.signalvision.ui.signals.scanPermissions
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric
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
import kotlinx.coroutines.delay

/** Weak → strong, like most Wi-Fi heatmaps: red, yellow, green. */
internal fun heatColor(strength: Float): Color = if (strength < 0.5f) {
    lerp(Blackout.Red, HeatYellow, strength * 2f)
} else {
    lerp(HeatYellow, Blackout.Green, (strength - 0.5f) * 2f)
}

private val HeatYellow = Color(0xFFFFD60A)

/** Outcome of trying to start ARCore. */
private sealed interface ArStart {
    /** [depth]: the phone can measure depth, so walls and people in front can hide the glow. */
    data class Ready(val session: Session, val depth: Boolean) : ArStart
    data object InstallRequested : ArStart
    data class Failed(val message: String) : ArStart
}

private fun startAr(activity: Activity, userRequestedInstall: Boolean): ArStart = try {
    when (ArCoreApk.getInstance().requestInstall(activity, userRequestedInstall)) {
        ArCoreApk.InstallStatus.INSTALL_REQUESTED -> ArStart.InstallRequested

        else -> {
            val session = Session(activity)
            val depth = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
            session.configure(
                Config(session).apply {
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    focusMode = Config.FocusMode.AUTO
                    // Depth (where supported) tells how far each pixel is; planes and lighting aren't needed.
                    depthMode = if (depth) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
                    planeFindingMode = Config.PlaneFindingMode.DISABLED
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                }
            )
            ArStart.Ready(session, depth)
        }
    }
} catch (_: UnavailableUserDeclinedInstallationException) {
    ArStart.Failed("Needs Google Play Services for AR")
} catch (_: UnavailableDeviceNotCompatibleException) {
    ArStart.Failed("This phone doesn't support AR")
} catch (_: UnavailableArcoreNotInstalledException) {
    ArStart.Failed("Google Play Services for AR isn't installed")
} catch (_: UnavailableApkTooOldException) {
    ArStart.Failed("Update Google Play Services for AR")
} catch (_: UnavailableSdkTooOldException) {
    ArStart.Failed("Update the app to use AR")
} catch (e: Exception) {
    ArStart.Failed("AR couldn't start: ${e.message ?: e.javaClass.simpleName}")
}

@Composable
fun ArScreen(signals: SignalsViewModel, map: MapViewModel, log: SignalLogViewModel) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var hasCamera by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasCamera = granted(Manifest.permission.CAMERA)
    }
    var mode by rememberSaveable { mutableStateOf(ArMode.LOCATE) }
    // Locate needs only the radios; the camera is asked for once you open the AR view.
    LaunchedEffect(mode) {
        val wanted = scanPermissions + rttPermissions + if (mode == ArMode.AR) arrayOf(Manifest.permission.CAMERA) else emptyArray()
        val missing = wanted.filterNot(::granted)
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }

    val locate = remember { LocateState(signals::latest, RttRanger(context)) }
    val state = remember { ArState(signals::latest, locate::estimate) }
    val renderer = remember {
        ArRenderer({ ContextCompat.getDisplayOrDefault(context) }, locate::estimate) { f ->
            state.onFrame(f)
            locate.onFrame(f)
        }
    }
    val motion = remember { MotionPose(context, locate::onPose) }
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
    var depthOn by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var installRequested by remember { mutableStateOf(false) }

    // Scanning runs while this tab is visible; ARCore only in the AR view, the motion sensors in Locate.
    // Each switch starts the search over: the two measure positions differently.
    LifecycleResumeEffect(hasCamera, mode) {
        locate.reset()
        if (mode == ArMode.LOCATE) {
            motion.start()
        } else {
            if (hasCamera && activity != null && error == null && session == null) {
                when (val r = startAr(activity, userRequestedInstall = !installRequested)) {
                    is ArStart.Ready -> {
                        session = r.session
                        depthOn = r.depth
                        renderer.useDepth = r.depth
                    }

                    ArStart.InstallRequested -> installRequested = true

                    // Play Store opens; we retry on resume
                    is ArStart.Failed -> error = r.message
                }
            }
            session?.let { s ->
                try {
                    s.resume()
                    state.resetWorld()
                    renderer.ir.reset()
                    renderer.session = s
                    glView.onResume()
                } catch (_: CameraNotAvailableException) {
                    error = "Camera is busy in another app"
                } catch (_: SecurityException) {
                    hasCamera = false
                }
            }
        }
        signals.start()
        onPauseOrDispose {
            motion.stop()
            glView.onPause()
            session?.pause()
            signals.stop()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            renderer.session = null
            session?.close()
            locate.close()
            renderer.ir.close()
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
    LaunchedEffect(targetId, target != null) {
        if (targetId == null) {
            locate.setTarget(null)
        } else if (target != null) {
            locate.setTarget(target)
        }
    }
    var picking by remember { mutableStateOf(false) }
    var renamingId by remember { mutableStateOf<String?>(null) }
    val layers by state.layers.collectAsStateWithLifecycle()
    var showLayers by remember { mutableStateOf(false) }
    LaunchedEffect(layers) {
        renderer.glowOn = ArLayer.GLOW in layers
        renderer.ir.enabled = ArLayer.IR in layers
    }
    val arLayers = if (mode == ArMode.AR) layers else emptySet()
    val cells = rememberCells(ArLayer.CELL in arLayers)
    GeoFeeds(state, map, log, arLayers)
    val locateUi by locate.ui.collectAsStateWithLifecycle()
    val arReady = mode == ArMode.AR && hasCamera && error == null

    Box(Modifier.fillMaxSize().background(Blackout.Black)) {
        when {
            mode == ArMode.LOCATE -> LocateOverlay(locateUi)

            !hasCamera -> Message("The AR view needs the camera", "Allow") { launcher.launch(arrayOf(Manifest.permission.CAMERA)) }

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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TargetBar(
                target,
                targetId != null,
                onPick = { picking = true },
                onLayers = { showLayers = true },
                onClear = {
                    state.clear()
                    locate.reset()
                }
            )
            if (arReady) StatusChips(state, cells)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (arReady && ArLayer.GLOW in layers) Legend(Modifier, locateUi, target, depthOn)
            Segmented(ArMode.entries, mode, { it.label }, { mode = it }, Modifier.width(220.dp))
        }
    }

    if (showLayers) ArLayersSheet(layers, state::toggle) { showLayers = false }
    if (picking) {
        TargetPicker(
            sources,
            targetId,
            onDismiss = { picking = false },
            onRename = {
                picking = false
                renamingId = it
            }
        ) {
            state.setTarget(it)
            picking = false
        }
    }
    sources.find { it.id == renamingId }?.let { s ->
        RenameSheet(s, onSave = { signals.rename(s.id, it) }, onDismiss = { renamingId = null })
    }
}

@Composable
internal fun TargetBar(target: SignalSource?, hasTarget: Boolean, onPick: () -> Unit, onLayers: () -> Unit, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .weight(1f)
                .height(46.dp)
                .glass()
                .clickable(onClick = onPick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (target != null) {
                Icon(
                    if (target.kind == SignalKind.WIFI) Icons.Filled.Wifi else Icons.Filled.Bluetooth,
                    null,
                    tint = heatColor(Finder.strength(target.smoothedRssi)),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                when {
                    target != null -> target.label
                    hasTarget -> "Signal not heard"
                    else -> "Pick a signal"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (target != null) Blackout.Text else Blackout.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (target != null) {
                Text(
                    "${target.smoothedRssi.toInt()} dBm",
                    style = MaterialTheme.typography.labelMedium.merge(Numeric),
                    color = Blackout.TextDim
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.ExpandMore, "Pick another signal", tint = Blackout.TextDim, modifier = Modifier.size(18.dp))
        }
        RoundButton(Icons.Outlined.Layers, "Choose what to show", onLayers)
        RoundButton(Icons.Outlined.RestartAlt, "Start over: forget the readings", onClear)
    }
}

/** Wi-Fi round-trip-time ranging needs the nearby-devices permission from Android 13. */
private val rttPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES) else emptyArray()

@Composable
private fun ArOverlayLayer(state: ArState) {
    val overlay by state.overlay.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f))
    }
    val wave by rememberInfiniteTransition(label = "source").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "wave"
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
            overlay.source?.let { p ->
                val c = Color.White
                if (p.onScreen) {
                    // Rings rippling out from the likely source.
                    val maxR = 56.dp.toPx()
                    for (i in 0 until 3) {
                        val t = (wave + i / 3f) % 1f
                        drawCircle(c.copy(alpha = 1f - t), radius = maxR * t, center = Offset(p.x, p.y), style = Stroke(2.5.dp.toPx()))
                    }
                    drawCircle(c, radius = 5.dp.toPx(), center = Offset(p.x, p.y))
                    val t = measurer.measure("${"%.1f".format(p.distanceMeters)} m", labelStyle.copy(color = c))
                    drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y + maxR * 0.6f + 8.dp.toPx()))
                } else {
                    // Arrow at the screen edge pointing to the source.
                    val len = 26.dp.toPx()
                    val alpha = 0.6f + 0.4f * (1f - wave)
                    rotate(Math.toDegrees(p.angle.toDouble()).toFloat(), Offset(p.x, p.y)) {
                        val path = Path().apply {
                            moveTo(p.x + len, p.y)
                            lineTo(p.x - len * 0.6f, p.y - len * 0.7f)
                            lineTo(p.x - len * 0.6f, p.y + len * 0.7f)
                            close()
                        }
                        drawPath(path, c.copy(alpha = alpha))
                    }
                    val t = measurer.measure("${"%.1f".format(p.distanceMeters)} m", labelStyle.copy(color = c))
                    val back = 44.dp.toPx()
                    val lx = (p.x - cos(p.angle) * back - t.size.width / 2f).coerceIn(4f, size.width - t.size.width - 4f)
                    val ly = (p.y - sin(p.angle) * back - t.size.height / 2f).coerceIn(4f, size.height - t.size.height - 4f)
                    drawText(t, topLeft = Offset(lx, ly))
                }
            }
            for (m in overlay.geoMarkers) {
                val c = Color(m.color.toInt())
                val r = 9.dp.toPx() * m.scale
                val at = Offset(m.x, m.y)
                if (m.layer == ArLayer.CAMERAS) {
                    // A diamond on a short stalk, like a pin standing on the spot.
                    drawLine(c.copy(alpha = 0.6f), at, Offset(m.x, m.y + r * 3f), 2.dp.toPx())
                    val path = Path().apply {
                        moveTo(m.x, m.y - r)
                        lineTo(m.x + r, m.y)
                        lineTo(m.x, m.y + r)
                        lineTo(m.x - r, m.y)
                        close()
                    }
                    drawPath(path, c)
                    drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
                } else {
                    drawCircle(c.copy(alpha = 0.35f), radius = r * 1.8f, center = at)
                    drawCircle(c, radius = r * 0.7f, center = at)
                }
                val t = measurer.measure(
                    "${m.label} · ${m.distanceM.toInt()} m",
                    labelStyle.copy(color = c, fontSize = (11 * m.scale + 2).sp)
                )
                drawRoundRect(
                    Blackout.Glass,
                    Offset(m.x - t.size.width / 2f - 8f, m.y - r - t.size.height - 8f),
                    androidx.compose.ui.geometry.Size(t.size.width + 16f, t.size.height + 4f),
                    CornerRadius((t.size.height + 4f) / 2f)
                )
                drawText(t, topLeft = Offset(m.x - t.size.width / 2f, m.y - r - t.size.height - 6f))
            }
            for (s in overlay.irSpots) {
                val at = Offset(s.x, s.y)
                val r = 16.dp.toPx()
                drawCircle(IrPurple.copy(alpha = 0.4f + 0.6f * s.confidence), radius = r, center = at, style = Stroke(2.5.dp.toPx()))
                drawCircle(IrPurple.copy(alpha = 0.25f), radius = r * (1f + wave * 0.6f), center = at, style = Stroke(1.dp.toPx()))
                val t = measurer.measure("IR", labelStyle.copy(color = IrPurple))
                drawText(t, topLeft = Offset(s.x - t.size.width / 2f, s.y + r + 4.dp.toPx()))
            }
            // Centre reticle with the live reading.
            val centre = Offset(size.width / 2f, size.height / 2f)
            val live = overlay.live
            val liveColor = if (live == null) Blackout.TextDim else heatColor(Finder.strength(live.rssi.toFloat()))
            drawCircle(liveColor, radius = 16.dp.toPx(), center = centre, style = Stroke(1.5.dp.toPx()))
            drawCircle(liveColor, radius = 2.5.dp.toPx(), center = centre)
            if (live != null) {
                val t = measurer.measure("${live.rssi} dBm", labelStyle.copy(color = liveColor))
                drawText(t, topLeft = Offset(centre.x - t.size.width / 2f, centre.y + 24.dp.toPx()))
            }
        }
        overlay.hint?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 140.dp)
                    .glass()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
internal fun Legend(modifier: Modifier, ui: LocateUi, target: SignalSource?, depthOn: Boolean) {
    Column(
        modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(legendText(ui, target), style = MaterialTheme.typography.bodyMedium, color = Blackout.Text)
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xFF8A8A8A), GlowGreen, HeatYellow)), RoundedCornerShape(2.dp))
        )
        Row {
            Text("Unlikely", style = MaterialTheme.typography.labelSmall, color = Blackout.TextDim)
            Spacer(Modifier.weight(1f))
            if (ui.readings > 0) {
                Text("${ui.readings} readings", style = MaterialTheme.typography.labelSmall.merge(Numeric), color = Blackout.TextFaint)
                Spacer(Modifier.weight(1f))
            }
            Text("Likely source", style = MaterialTheme.typography.labelSmall, color = Blackout.TextDim)
        }
        if (!depthOn) {
            Text(
                "This phone can't measure depth, so walls won't hide the colour",
                style = MaterialTheme.typography.labelSmall,
                color = Blackout.TextFaint
            )
        }
    }
}

private val GlowGreen = Color(0xFF30D158)

/** One short line telling you what to do next: the same steps as Locate, so the colour sharpens. */
internal fun legendText(ui: LocateUi, target: SignalSource?): String = when {
    target == null -> "Pick a signal at the top"

    !ui.tracking -> ui.hint ?: "Move the phone slowly"

    ui.distanceM == null -> "Turn slowly on the spot. The colour shows where it's likely to be"

    else -> when (ui.instruction.move) {
        Move.SPIN -> if (ui.glowSure < GLOW_SHOWS) {
            "Keep turning slowly. The colour appears once it's narrowed down"
        } else {
            "Keep turning slowly to sharpen the colour"
        }

        Move.STEP_ASIDE -> "Take a few steps to the side, then turn again"

        Move.WALK -> "Walk toward the ${if (ui.glowSure < GLOW_SHOWS) "marker" else "colour"} · about ${formatMetres(ui.distanceM)}"

        Move.FOUND -> "It's right here"
    } + if (ui.slow) " · updates slowly" else ""
}

/** Below this the glow is too faint to call "the colour" (see [app.signalvision.locate.Heat.sure]). */
private const val GLOW_SHOWS = 0.5f

private fun formatMetres(m: Float) = if (m < 10f) "${"%.1f".format(m)} m" else "${m.toInt()} m"

@Composable
private fun Message(text: String, action: String?, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Outlined.ViewInAr, null, tint = Blackout.TextFaint, modifier = Modifier.size(40.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim, textAlign = TextAlign.Center)
        if (action != null) PrimaryButton(action, onAction)
    }
}

@Composable
private fun TargetPicker(
    sources: List<SignalSource>,
    current: String?,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onPick: (String) -> Unit
) {
    Sheet(onDismiss, title = "Show signal") {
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
                        .background(if (s.id == current) Blackout.SurfaceHigh else Color.Transparent)
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (s.kind == SignalKind.WIFI) Icons.Filled.Wifi else Icons.Filled.Bluetooth,
                        null,
                        tint = heatColor(Finder.strength(s.smoothedRssi)),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (s.connected) Text("Connected · fast", style = MaterialTheme.typography.bodySmall, color = Blackout.Green)
                    }
                    Text("${s.smoothedRssi.toInt()}", style = MaterialTheme.typography.bodySmall.merge(Numeric), color = Blackout.TextDim)
                    if (s.id == current) {
                        IconButton(onClick = { onRename(s.id) }, modifier = Modifier.padding(start = 4.dp).size(36.dp)) {
                            Icon(Icons.Outlined.Edit, "Name this signal", tint = Blackout.TextDim, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private val IrPurple = Blackout.Purple

/** Mobile cells, refreshed every few seconds while the cell layer is on. */
@Composable
private fun rememberCells(on: Boolean): List<CellReading>? {
    val context = LocalContext.current
    var cells by remember { mutableStateOf<List<CellReading>?>(null) }
    LaunchedEffect(on) {
        if (!on) {
            cells = null
            return@LaunchedEffect
        }
        val monitor = CellMonitor(context)
        while (true) {
            cells = monitor.read()
            delay(CELL_REFRESH_MS)
        }
    }
    return cells
}

/**
 * Feeds the camera and logged-signal layers while either is on: GPS fixes and compass headings tie
 * the AR world to the map, and the cameras and logged signals near you become [GeoItem]s.
 */
@Composable
private fun GeoFeeds(state: ArState, map: MapViewModel, log: SignalLogViewModel, layers: Set<ArLayer>) {
    val context = LocalContext.current
    val on = ArLayer.CAMERAS in layers || ArLayer.LOGGED in layers
    val tracker = remember { LocationTracker(context, intervalMs = 1_000L, minDistanceM = 0f) }
    LifecycleResumeEffect(on) {
        if (on && tracker.hasPermission()) tracker.start()
        onPauseOrDispose { tracker.stop() }
    }
    LaunchedEffect(ArLayer.LOGGED in layers) { log.setArPinsWanted(ArLayer.LOGGED in layers) }
    DisposableEffect(Unit) { onDispose { log.setArPinsWanted(false) } }

    val location by tracker.location.collectAsStateWithLifecycle()
    val cameras by map.everyCamera.collectAsStateWithLifecycle()
    val pins by log.arPins.collectAsStateWithLifecycle()
    var loadedAt by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    LaunchedEffect(location) {
        val l = location ?: return@LaunchedEffect
        state.onLocation(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 50f)
        val last = loadedAt
        if (on && (last == null || Geo.distance(last.first, last.second, l.latitude, l.longitude) > RELOAD_AFTER_M)) {
            loadedAt = l.latitude to l.longitude
            map.loadAround(l.latitude, l.longitude)
        }
    }
    // The compass needs a rough position for the magnetic declination; restart once there is one.
    val hasFix = location != null
    LaunchedEffect(on, hasFix) {
        if (!on) return@LaunchedEffect
        val l = location
        Compass.headings(context, l?.latitude, l?.longitude).collect(state::onHeading)
    }
    val roughly = location?.let { (it.latitude * 2000).toInt() to (it.longitude * 2000).toInt() } // ~50 m steps
    LaunchedEffect(on, cameras, pins, roughly) {
        val l = location
        state.setGeoItems(if (!on || l == null) emptyList() else geoItems(l.latitude, l.longitude, cameras.values, pins))
    }
}

private fun geoItems(lat: Double, lon: Double, cameras: Collection<Camera>, pins: List<EstimatedSource>): List<GeoItem> {
    fun near(a: Double, b: Double) = Geo.distance(lat, lon, a, b) <= ITEMS_WITHIN_M
    val cams = cameras.filter { near(it.lat, it.lon) }.map { c ->
        GeoItem(
            c.id,
            c.lat,
            c.lon,
            c.kind.label.substringBefore(" (") + if (c.isUserAdded) " (yours)" else "",
            c.kind.color,
            if (c.kind == CameraKind.GUARD) 1.5f else CAMERA_HEIGHT_M,
            ArLayer.CAMERAS
        )
    }
    val logged = pins.mapNotNull { p ->
        val la = p.estimate.lat ?: return@mapNotNull null
        val lo = p.estimate.lon ?: return@mapNotNull null
        if (!near(la, lo)) return@mapNotNull null
        GeoItem("log/${p.summary.id}", la, lo, logLabel(p.summary), LOGGED_COLOR, 1.2f, ArLayer.LOGGED)
    }
    return cams + logged
}

/** Map-layer status and the cell reading under the top bar. */
@Composable
private fun StatusChips(state: ArState, cells: List<CellReading>?) {
    val overlay by state.overlay.collectAsStateWithLifecycle()
    overlay.geoStatus?.let { Chip(it, Blackout.TextDim) }
    if (cells != null) {
        val serving = cells.firstOrNull()
        if (serving == null) {
            Chip("No mobile signal", Blackout.TextDim)
        } else {
            val neighbours = cells.size - cells.count { it.registered }
            val c = heatColor(Cells.strength(serving.dbm))
            Row(Modifier.glass().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.SignalCellularAlt, null, tint = c, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    Cells.summary(serving) + if (neighbours > 0) " · +$neighbours" else "",
                    style = MaterialTheme.typography.labelMedium.merge(Numeric),
                    color = Blackout.Text
                )
            }
        }
    }
}

@Composable
internal fun Chip(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = Modifier.glass().padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Composable
private fun ArLayersSheet(layers: Set<ArLayer>, onToggle: (ArLayer) -> Unit, onDismiss: () -> Unit) {
    Sheet(onDismiss, title = "Show") {
        Column(Modifier.padding(horizontal = 24.dp)) {
            ArLayer.entries.forEach { layer -> SwitchRow(layer.label, layer in layers, { onToggle(layer) }) }
        }
    }
}

private const val CELL_REFRESH_MS = 3_000L
private const val RELOAD_AFTER_M = 150.0
private const val ITEMS_WITHIN_M = 200.0
private const val CAMERA_HEIGHT_M = 3f
private const val LOGGED_COLOR = 0xFFFF375F
