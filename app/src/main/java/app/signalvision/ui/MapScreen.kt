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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.signalvision.data.CameraDraft
import app.signalvision.data.UserCameras
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.RoundButton
import app.signalvision.ui.common.glass
import app.signalvision.ui.log.EstimatedSource
import app.signalvision.ui.log.RecordFab
import app.signalvision.ui.log.RecordingBanner
import app.signalvision.ui.log.SignalLogCard
import app.signalvision.ui.log.SignalLogSheet
import app.signalvision.ui.log.SignalLogViewModel
import app.signalvision.ui.log.logLabel
import app.signalvision.ui.log.rememberRecordToggle
import app.signalvision.ui.map.CameraMapController
import app.signalvision.ui.map.MapLibreView
import app.signalvision.ui.theme.Blackout
import kotlinx.coroutines.launch

@Composable
fun MapScreen(vm: MapViewModel, logVm: SignalLogViewModel) {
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

    val recording by logVm.recording.collectAsStateWithLifecycle()
    val logSummaries by logVm.summaries.collectAsStateWithLifecycle()
    val logSamples by logVm.sampleCount.collectAsStateWithLifecycle()
    val logSelected by logVm.selected.collectAsStateWithLifecycle()
    val estimates by logVm.estimates.collectAsStateWithLifecycle()
    val showAllEstimates by logVm.showAll.collectAsStateWithLifecycle()
    var showLog by rememberSaveable { mutableStateOf(false) }
    val toggleRecording = rememberRecordToggle()

    var controller by remember { mutableStateOf<CameraMapController?>(null) }
    var following by remember { mutableStateOf(false) }
    var showLayers by rememberSaveable { mutableStateOf(false) }
    var showNearby by rememberSaveable { mutableStateOf(false) }
    var hasPermission by remember { mutableStateOf(vm.locationTracker.hasPermission()) }
    var centerOnFirstFix by remember { mutableStateOf(false) }

    // ---- adding / moving / editing your own cameras ----
    val userCameraCount by vm.userCameras.collectAsStateWithLifecycle()
    var placing by remember { mutableStateOf<CameraEdit?>(null) }
    var editing by remember { mutableStateOf<CameraEdit?>(null) }

    fun startPlacing(edit: CameraEdit, lat: Double?, lon: Double?) {
        vm.select(null)
        logVm.select(null)
        placing = edit
        if (lat != null && lon != null) controller?.moveTo(lat, lon, 19.0)
    }

    // ---- location permission + tracking tied to the screen lifecycle ----
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = result.values.any { it }
        if (hasPermission) {
            vm.locationTracker.start()
            centerOnFirstFix = true
        } else {
            scope.launch { snackbar.showSnackbar("No location access") }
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
    val countCells by vm.countCells.collectAsStateWithLifecycle()
    LaunchedEffect(controller, countCells) { controller?.setCounts(countCells) }
    LaunchedEffect(controller, selected) { controller?.setSelected(selected) }
    val markers = remember(logSelected, estimates) {
        estimates.filter { it.summary.id != logSelected?.summary?.id }.map { signalMarker(it, selected = false) } +
            listOfNotNull(logSelected?.let { signalMarker(it, selected = true) })
    }
    LaunchedEffect(controller, logSelected, markers) { controller?.setSignals(logSelected?.estimate?.cells.orEmpty(), markers) }
    LaunchedEffect(controller, logSelected?.summary?.id) {
        val e = logSelected?.estimate ?: return@LaunchedEffect
        controller?.moveTo(e.lat ?: e.centroidLat, e.lon ?: e.centroidLon, 17.5)
    }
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
                scope.launch { snackbar.showSnackbar("Location is off") }
                context.startActivitySafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }

            location == null -> {
                centerOnFirstFix = true
                scope.launch { snackbar.showSnackbar("Finding you…") }
            }

            else -> controller?.followUser()
        }
    }

    Box(Modifier.fillMaxSize().background(Blackout.Black)) {
        MapLibreView(
            modifier = Modifier.fillMaxSize(),
            onReady = { mapView, map ->
                val c = CameraMapController(
                    context,
                    mapView,
                    map,
                    object : CameraMapController.Listener {
                        override fun onViewportChanged(bbox: app.signalvision.data.BBox, zoom: Double) = vm.onViewportChanged(bbox, zoom)
                        override fun onCameraTapped(id: String) {
                            if (placing != null) return
                            logVm.select(null)
                            vm.select(id)
                        }
                        override fun onEmptyTap() {
                            vm.select(null)
                            logVm.select(null)
                        }
                        override fun onSignalTapped(id: String) {
                            if (placing != null) return
                            vm.select(null)
                            logVm.select(id)
                        }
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Hud(
                status = status,
                visibleCount = visibleCount,
                onRetry = vm::refresh,
                onNearby = { showNearby = true }
            )
            RecordingBanner(recording, Modifier.padding(top = 8.dp))
        }

        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = 14.dp, bottom = if (selected != null || logSelected != null) 0.dp else 24.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(visible = selected == null && logSelected == null && placing == null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
                    RoundButton(Icons.Outlined.Layers, "Layers", { showLayers = true })
                    RoundButton(Icons.Outlined.Timeline, "Signal log", { showLog = true })
                    RoundButton(Icons.Outlined.AddLocationAlt, "Add a camera you spotted", {
                        val here = location
                        startPlacing(CameraEdit(null, 0.0, 0.0, CameraDraft()), here?.latitude, here?.longitude)
                    })
                    RecordFab(recording, toggleRecording)
                    Spacer(Modifier.height(4.dp))
                    RoundButton(
                        if (following) Icons.Filled.Navigation else Icons.Outlined.NearMe,
                        "My location",
                        ::onLocate,
                        active = following,
                        size = 54.dp
                    )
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
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                    userActions = if (cam.isUserAdded) {
                        UserCameraActions(
                            onEdit = { editing = CameraEdit(cam.id, cam.lat, cam.lon, UserCameras.toDraft(cam.tags)) },
                            onMove = {
                                startPlacing(CameraEdit(cam.id, cam.lat, cam.lon, UserCameras.toDraft(cam.tags)), cam.lat, cam.lon)
                            },
                            onDelete = { vm.deleteUserCamera(cam.id) },
                            onAddToOsm = {
                                context.startActivitySafely(Intent(Intent.ACTION_VIEW, UserCameras.osmEditUrl(cam.lat, cam.lon).toUri()))
                            }
                        )
                    } else {
                        null
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = selected == null && logSelected != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it }
        ) {
            val item = logSelected
            if (item != null) {
                val e = item.estimate
                SignalLogCard(
                    item = item,
                    onClose = { logVm.select(null) },
                    onDirections = if (e.lat != null) {
                        { context.startActivitySafely(Intent(Intent.ACTION_VIEW, "geo:${e.lat},${e.lon}?q=${e.lat},${e.lon}".toUri())) }
                    } else {
                        null
                    },
                    onDelete = { logVm.delete(item.summary.id) },
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                    onMarkCamera = {
                        val note = "Found by its ${if (item.summary.kind == "WIFI") "Wi-Fi" else "Bluetooth"} signal: ${logLabel(
                            item.summary
                        )}"
                        startPlacing(CameraEdit(null, 0.0, 0.0, CameraDraft(note = note)), e.lat ?: e.centroidLat, e.lon ?: e.centroidLon)
                    }
                )
            }
        }

        placing?.let { p ->
            Crosshair(Modifier.align(Alignment.Center))
            PlacingPanel(
                moving = p.id != null,
                onMyLocation = ::onLocate,
                onCancel = { placing = null },
                onConfirm = {
                    val (lat, lon) = controller?.center() ?: return@PlacingPanel
                    placing = null
                    if (p.id != null) vm.saveUserCamera(p.id, lat, lon, p.draft) else editing = p.copy(lat = lat, lon = lon)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            )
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
            onReload = {
                vm.refresh()
                showLayers = false
            },
            onClearCache = {
                vm.clearCache()
                showLayers = false
            },
            onDismiss = { showLayers = false },
            userCameraCount = userCameraCount.size,
            onExportUserCameras = { shareGeoJson(context, vm.exportUserCameras()) }
        )
    }
    editing?.let { edit ->
        CameraEditorSheet(
            edit = edit,
            onSave = { draft ->
                editing = null
                vm.saveUserCamera(edit.id, edit.lat, edit.lon, draft)
                scope.launch { snackbar.showSnackbar("Saved on this phone") }
            },
            onDismiss = { editing = null }
        )
    }
    if (showLog) {
        SignalLogSheet(
            summaries = logSummaries,
            totalSamples = logSamples,
            showAll = showAllEstimates,
            onShowAll = logVm::setShowAll,
            onPick = {
                showLog = false
                vm.select(null)
                logVm.select(it.id)
            },
            onDeleteAll = {
                showLog = false
                logVm.deleteAll()
            },
            onDismiss = { showLog = false }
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
}

/** A small pill at the top: how the camera layer is doing. Tap for the nearest list, or to retry. */
@Composable
internal fun Hud(status: ScanStatus, visibleCount: Int, onRetry: () -> Unit, onNearby: () -> Unit) {
    val (text, color) = when (status) {
        ScanStatus.Scanning -> "Loading cameras" to Blackout.TextDim

        ScanStatus.ZoomIn -> "Zoom in to see cameras" to Blackout.TextDim

        is ScanStatus.Counted -> "About ${"%,d".format(status.estimate)} cameras · zoom in" to Blackout.Text

        is ScanStatus.Error -> "Couldn't load · Retry" to Blackout.Red

        ScanStatus.Idle -> when (visibleCount) {
            0 -> "No mapped cameras here" to Blackout.TextDim
            1 -> "1 camera" to Blackout.Text
            else -> "$visibleCount cameras" to Blackout.Text
        }
    }
    Row(
        Modifier
            .glass()
            .clickable(onClick = if (status is ScanStatus.Error) onRetry else onNearby)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (status == ScanStatus.Scanning) {
            CircularProgressIndicator(Modifier.size(10.dp), color = Blackout.Text, strokeWidth = 1.5.dp)
        } else {
            Dot(if (status is ScanStatus.Idle && visibleCount > 0) Blackout.Green else color, 7.dp)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
    }
}

internal fun Context.startActivitySafely(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}

internal fun kindColor(argb: Long) = Color(argb.toInt())

/** Radius drawn around a signal that could only be placed roughly (not enough walking for an estimate). */
private const val ROUGH_RADIUS_M = 30.0

private fun signalMarker(item: EstimatedSource, selected: Boolean): CameraMapController.SignalMarker {
    val e = item.estimate
    val rough = e.lat == null
    return CameraMapController.SignalMarker(
        id = item.summary.id,
        lat = e.lat ?: e.centroidLat,
        lon = e.lon ?: e.centroidLon,
        radiusM = if (rough) ROUGH_RADIUS_M else maxOf(e.uncertaintyM?.toDouble() ?: 0.0, 5.0),
        label = logLabel(item.summary),
        selected = selected,
        rough = rough
    )
}
