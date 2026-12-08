package app.signalvision.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.ui.map.CameraMapController
import app.signalvision.ui.map.MapLibreView
import app.signalvision.ui.theme.HudTitle
import app.signalvision.ui.theme.Neon
import kotlinx.coroutines.launch

@Composable
fun MapScreen(vm: MapViewModel, onOpenDetector: () -> Unit, onOpenSignals: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val cameras by vm.cameras.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val visibleCount by vm.visibleCount.collectAsStateWithLifecycle()
    val kindCounts by vm.kindCounts.collectAsStateWithLifecycle()

    var controller by remember { mutableStateOf<CameraMapController?>(null) }
    var following by remember { mutableStateOf(false) }
    var showLayers by rememberSaveable { mutableStateOf(false) }
    var showNearby by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var hasPermission by remember { mutableStateOf(vm.locationTracker.hasPermission()) }
    var centerOnFirstFix by remember { mutableStateOf(false) }

    // ---- location permission + tracking tied to the screen lifecycle ----
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = result.values.any { it }
        if (hasPermission) {
            vm.locationTracker.start()
            centerOnFirstFix = true
        } else {
            scope.launch { snackbar.showSnackbar("Location is off. You can still pan the map to explore.") }
        }
    }
    val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!hasPermission && !askedOnce) {
            askedOnce = true
            permissionLauncher.launch(locationPermissions)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    hasPermission = vm.locationTracker.hasPermission()
                    vm.locationTracker.start()
                }

                Lifecycle.Event.ON_STOP -> vm.locationTracker.stop()

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ---- push state into the map ----
    LaunchedEffect(controller, settings.style) { controller?.setMapStyle(settings.style) }
    LaunchedEffect(controller, cameras, settings.showCones) { controller?.setCameras(cameras, settings.showCones) }
    LaunchedEffect(controller, selected) { controller?.setSelected(selected) }
    LaunchedEffect(controller, location) {
        val c = controller ?: return@LaunchedEffect
        c.setLocation(location)
        if (location != null && centerOnFirstFix) {
            centerOnFirstFix = false
            c.followUser()
        }
    }

    fun onLocate() {
        when {
            !hasPermission -> permissionLauncher.launch(locationPermissions)

            !vm.locationTracker.isLocationEnabled() -> {
                scope.launch { snackbar.showSnackbar("Turn on location services to find your position.") }
                context.startActivitySafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }

            location == null -> {
                centerOnFirstFix = true
                scope.launch { snackbar.showSnackbar("Waiting for a location fix…") }
            }

            else -> controller?.followUser()
        }
    }

    Box(Modifier.fillMaxSize().background(Neon.Ink)) {
        MapLibreView(
            modifier = Modifier.fillMaxSize(),
            onReady = { mapView, map ->
                val c = CameraMapController(
                    context,
                    mapView,
                    map,
                    object : CameraMapController.Listener {
                        override fun onViewportChanged(bbox: app.signalvision.data.BBox, zoom: Double) = vm.onViewportChanged(bbox, zoom)
                        override fun onCameraTapped(id: String) = vm.select(id)
                        override fun onEmptyTap() = vm.select(null)
                        override fun onFollowModeChanged(isFollowing: Boolean) {
                            following = isFollowing
                        }
                    }
                )
                val saved = vm.savedCamera()
                if (saved != null) {
                    c.moveTo(saved.lat, saved.lon, saved.zoom, animate = false)
                } else {
                    c.moveTo(20.0, 0.0, 1.5, animate = false)
                    centerOnFirstFix = true
                }
                controller = c
            }
        )

        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Hud(
                status = status,
                visibleCount = visibleCount,
                onRetry = vm::refresh,
                onAbout = { showAbout = true }
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = 14.dp, bottom = if (selected != null) 0.dp else 24.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(visible = selected == null) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
                    HudFab(onClick = onOpenSignals) { Icon(Icons.Filled.Radar, "Scan Wi-Fi and Bluetooth for cameras") }
                    HudFab(onClick = onOpenDetector) { Icon(Icons.Filled.CenterFocusWeak, "Scan for IR lights and lenses") }
                    HudFab(onClick = { showLayers = true }) { Icon(Icons.Filled.Layers, "Layers") }
                    HudFab(onClick = { showNearby = true }) { Icon(Icons.AutoMirrored.Filled.List, "Nearby cameras") }
                    HudFab(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Rescan this area") }
                    FloatingActionButton(
                        onClick = ::onLocate,
                        containerColor = if (following) Neon.Cyan else Neon.PanelSolid,
                        contentColor = if (following) Neon.Ink else Neon.Cyan,
                        shape = CircleShape,
                        modifier = Modifier.border(1.dp, Neon.Cyan.copy(alpha = 0.6f), CircleShape)
                    ) {
                        Icon(if (following) Icons.Filled.GpsFixed else Icons.Filled.LocationSearching, "My location")
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = selected != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it }
        ) {
            val cam = selected
            if (cam != null) {
                CameraDetailCard(
                    camera = cam,
                    userLocation = location,
                    onClose = { vm.select(null) },
                    onOpenOsm = { context.startActivitySafely(Intent(Intent.ACTION_VIEW, cam.osmUrl.toUri())) },
                    onDirections = {
                        context.startActivitySafely(
                            Intent(Intent.ACTION_VIEW, "geo:${cam.lat},${cam.lon}?q=${cam.lat},${cam.lon}(Camera)".toUri())
                        )
                    },
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                )
            }
        }

        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 96.dp)
        )
    }

    if (showLayers) {
        LayersSheet(
            settings = settings,
            counts = kindCounts,
            onToggleKind = vm::toggleKind,
            onCones = vm::setShowCones,
            onStyle = vm::setStyle,
            onClearCache = {
                vm.clearCache()
                showLayers = false
            },
            onDismiss = { showLayers = false }
        )
    }
    if (showNearby) {
        NearbySheet(
            items = remember(cameras, location) { vm.nearby() },
            fromUser = location != null,
            onPick = { cam ->
                showNearby = false
                vm.select(cam.id)
                controller?.flyToCamera(cam)
            },
            onDismiss = { showNearby = false }
        )
    }
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
}

@Composable
private fun Hud(status: ScanStatus, visibleCount: Int, onRetry: () -> Unit, onAbout: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Neon.Panel)
            .border(1.dp, Neon.Line, RoundedCornerShape(14.dp))
            .clickable(enabled = status is ScanStatus.Error, onClick = onRetry)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("SIGNAL VISION", style = HudTitle, color = Neon.Cyan)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (text, color) = when (status) {
                    ScanStatus.Scanning -> "SCANNING FOR CAMERAS…" to Neon.Yellow

                    ScanStatus.ZoomIn -> "ZOOM IN TO SCAN FOR CAMERAS" to Neon.TextDim

                    is ScanStatus.Error -> "SCAN FAILED · TAP TO RETRY" to Neon.Magenta

                    ScanStatus.Idle -> if (visibleCount == 0) {
                        "NO CAMERAS MAPPED HERE YET" to Neon.TextDim
                    } else {
                        "$visibleCount ${if (visibleCount == 1) "CAMERA" else "CAMERAS"} IN VIEW" to Neon.Green
                    }
                }
                if (status == ScanStatus.Scanning) {
                    CircularProgressIndicator(Modifier.size(10.dp), color = Neon.Yellow, strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(6.dp))
                } else {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(7.dp))
                }
                Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
            }
            if (status is ScanStatus.Error) {
                Text(
                    status.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Neon.TextDim,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (status == ScanStatus.Idle && visibleCount == 0) {
                Text(
                    "OpenStreetMap volunteers haven't mapped cameras in this area. That doesn't mean there are none.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neon.TextDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onAbout) { Icon(Icons.Outlined.Info, "About", tint = Neon.TextDim) }
    }
}

@Composable
private fun HudFab(onClick: () -> Unit, content: @Composable () -> Unit) {
    SmallFloatingActionButton(
        onClick = onClick,
        containerColor = Neon.PanelSolid,
        contentColor = Neon.Cyan,
        shape = CircleShape,
        modifier = Modifier.border(1.dp, Neon.Line, CircleShape),
        content = content
    )
}

internal fun Context.startActivitySafely(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}

internal fun kindColor(argb: Long) = Color(argb.toInt())
