package app.signalvision.ui

import android.app.Application
import android.content.Context
import android.location.Location
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.BuildConfig
import app.signalvision.data.BBox
import app.signalvision.data.Camera
import app.signalvision.data.CameraDataException
import app.signalvision.data.CameraDraft
import app.signalvision.data.CameraFetcher
import app.signalvision.data.CameraKind
import app.signalvision.data.CameraRepository
import app.signalvision.data.CountGrid
import app.signalvision.data.Geo
import app.signalvision.data.LocationTracker
import app.signalvision.data.OverpassEndpoint
import app.signalvision.data.QLeverEndpoint
import app.signalvision.data.UserCameras
import app.signalvision.log.SignalLogDb
import app.signalvision.log.UserCameraRow
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

enum class MapStyle(val label: String, val url: String) {
    DARK("Dark", "https://tiles.openfreemap.org/styles/dark"),
    STREETS("Streets", "https://tiles.openfreemap.org/styles/liberty"),
    LIGHT("Light", "https://tiles.openfreemap.org/styles/positron")
}

sealed interface ScanStatus {
    data object Idle : ScanStatus
    data object Scanning : ScanStatus
    data object ZoomIn : ScanStatus

    /** Zoomed out over more cameras than the map loads at once: numbered bubbles show about [estimate]. */
    data class Counted(val estimate: Long) : ScanStatus
    data class Error(val message: String) : ScanStatus
}

data class MapSettings(
    val enabledKinds: Set<CameraKind> = CameraKind.entries.toSet(),
    val showCones: Boolean = true,
    val style: MapStyle = MapStyle.DARK
)

data class SavedCamera(val lat: Double, val lon: Double, val zoom: Double)

class MapViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("signal_vision", Context.MODE_PRIVATE)

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    private val qlever = QLeverEndpoint(http, userAgent = USER_AGENT)

    private val repository = CameraRepository(
        // QLever first: separate infrastructure from Overpass and answered reliably in testing,
        // while both public Overpass servers were failing. Overpass stays as the fallback.
        CameraFetcher(listOf(qlever) + OverpassEndpoint.DEFAULT_URLS.map { OverpassEndpoint(http, it, USER_AGENT) }),
        File(app.filesDir, "camera_cache.json"),
        // Zoomed out: only QLever can answer for a whole country in a second or two.
        overview = qlever,
        overviewFile = File(app.filesDir, "camera_overview.json")
    )

    val locationTracker = LocationTracker(app)
    val location: StateFlow<Location?> = locationTracker.location

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<MapSettings> = _settings.asStateFlow()

    private val _status = MutableStateFlow<ScanStatus>(ScanStatus.Idle)
    val status: StateFlow<ScanStatus> = _status.asStateFlow()

    private val selectedId = MutableStateFlow<String?>(null)

    private val viewport = MutableStateFlow<BBox?>(null)
    private var zoom = 0.0

    private val dao = SignalLogDb.get(app).dao()

    /** Cameras you added, keyed like the OSM ones ("user/12"). */
    val userCameras: StateFlow<Map<String, Camera>> = dao.userCameras()
        .map { rows ->
            rows.mapNotNull { r ->
                runCatching { Json.decodeFromString(tagsSerializer, r.tagsJson) }.getOrNull()
                    ?.let { Camera(UserCameras.id(r.rowId), r.lat, r.lon, it) }
            }.associateBy { it.id }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val allCameras = combine(repository.cameras, userCameras) { osm, mine -> if (mine.isEmpty()) osm else osm + mine }

    /** Every loaded camera, OSM and yours, ignoring the map's layer filters (for the AR view). */
    val everyCamera: StateFlow<Map<String, Camera>> = allCameras.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** All loaded cameras that pass the layer filters. This is what the map draws. */
    val cameras: StateFlow<List<Camera>> = combine(allCameras, _settings) { all, s ->
        all.values.filter { it.kind in s.enabledKinds }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Count per kind of everything loaded, ignoring filters (for the layer sheet). */
    val kindCounts: StateFlow<Map<CameraKind, Int>> = combine(allCameras, viewport) { all, vp ->
        all.values.filter { vp == null || vp.contains(it.lat, it.lon) }.groupingBy { it.kind }.eachCount()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val visibleCount: StateFlow<Int> = combine(cameras, viewport) { list, vp ->
        if (vp == null) 0 else list.count { vp.contains(it.lat, it.lon) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Count squares whose cameras aren't loaded: the map draws them as numbered bubbles. */
    val countCells: StateFlow<List<CountGrid.Cell>> = combine(repository.counts, repository.loadedRegions) { grid, loaded ->
        grid?.cells()?.filter { CameraRepository.regionKey(it.lat, it.lon) !in loaded }.orEmpty()
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selected: StateFlow<Camera?> = combine(allCameras, selectedId) { all, id ->
        id?.let { all[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var scanJob: Job? = null

    init {
        viewModelScope.launch { repository.restore() }
    }

    // ---- viewport / scanning ----

    fun onViewportChanged(bbox: BBox, zoom: Double) {
        viewport.value = bbox
        this.zoom = zoom
        saveCamera(bbox, zoom)
        scan(bbox, zoom, force = false, debounceMs = 450)
    }

    /** Quietly loads the mapped cameras around a point (for the AR view), from the cache when it's fresh. */
    fun loadAround(lat: Double, lon: Double) {
        val dLat = AROUND_M / 111_320.0
        val dLon = dLat / cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        viewModelScope.launch {
            try {
                repository.ensureLoaded(BBox(lat - dLat, lon - dLon, lat + dLat, lon + dLon))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No network: the AR view shows what's cached.
            }
        }
    }

    fun refresh() {
        val vp = viewport.value ?: return
        scan(vp, zoom, force = true, debounceMs = 0)
    }

    private fun scan(bbox: BBox, zoom: Double, force: Boolean, debounceMs: Long) {
        // Only the debounce is cancelled when the map moves again; a request already sent to
        // Overpass is allowed to finish, since its result is cached and useful anyway.
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            delay(debounceMs)
            if (zoom < MIN_SCAN_ZOOM) {
                val seq = ++loadSeq
                // Zoomed out: counts for the world, and every camera where there aren't too many.
                if (!repository.isOverviewCovered(bbox)) _status.value = ScanStatus.Scanning
                viewModelScope.launch { loadOverview(bbox, force, seq) }
                return@launch
            }
            val seq = ++loadSeq
            // Known area: show it right away and refresh stale cells quietly.
            _status.value = if (!force && repository.isCovered(bbox)) ScanStatus.Idle else ScanStatus.Scanning
            viewModelScope.launch { load(bbox, force, seq) }
        }
    }

    private var loadSeq = 0

    private suspend fun loadOverview(bbox: BBox, force: Boolean, seq: Int) {
        val result = when (val r = repository.ensureOverview(bbox, force)) {
            is CameraRepository.OverviewResult.TooMany -> ScanStatus.Counted(r.estimate)

            // Say so when it failed (tap to retry), rather than going quiet.
            is CameraRepository.OverviewResult.Unavailable -> when {
                repository.isCovered(bbox) -> ScanStatus.Idle
                r.message != null -> ScanStatus.Error(r.message)
                else -> ScanStatus.ZoomIn
            }

            else -> ScanStatus.Idle
        }
        if (seq == loadSeq) _status.value = result
    }

    private suspend fun load(bbox: BBox, force: Boolean, seq: Int) {
        val result = try {
            when (repository.ensureLoaded(bbox, force)) {
                CameraRepository.LoadResult.AreaTooLarge -> ScanStatus.ZoomIn
                else -> ScanStatus.Idle
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CameraDataException) {
            ScanStatus.Error(e.message ?: "Could not reach OpenStreetMap")
        } catch (e: Exception) {
            ScanStatus.Error("Scan failed: ${e.message ?: e.javaClass.simpleName}")
        }
        // Loads run in order (the repository holds a fair mutex); only the newest sets the status.
        if (seq == loadSeq) _status.value = result
    }

    // ---- selection ----

    fun select(id: String?) {
        selectedId.value = id
    }

    // ---- cameras you added ----

    /** Adds a camera, or updates [id]'s position and details. */
    fun saveUserCamera(id: String?, lat: Double, lon: Double, draft: CameraDraft) {
        val tags = UserCameras.toTags(draft, LocalDate.now().toString())
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val existing = id?.let(UserCameras::rowId)?.let { dao.userCamera(it) }
            val row = UserCameraRow(
                rowId = existing?.rowId ?: 0,
                lat = lat,
                lon = lon,
                tagsJson = Json.encodeToString(tagsSerializer, tags),
                created = existing?.created ?: now,
                updated = now
            )
            val rowId = dao.saveUserCamera(row)
            selectedId.value = UserCameras.id(if (existing != null) existing.rowId else rowId)
        }
    }

    fun deleteUserCamera(id: String) {
        val rowId = UserCameras.rowId(id) ?: return
        if (selectedId.value == id) selectedId.value = null
        viewModelScope.launch(Dispatchers.IO) { dao.deleteUserCamera(rowId) }
    }

    /** Your cameras as a GeoJSON file's text. */
    fun exportUserCameras(): String = UserCameras.geoJson(userCameras.value.values.toList())

    // ---- settings ----

    fun toggleKind(kind: CameraKind) = updateSettings {
        copy(enabledKinds = if (kind in enabledKinds) enabledKinds - kind else enabledKinds + kind)
    }

    fun setShowCones(show: Boolean) = updateSettings { copy(showCones = show) }
    fun setStyle(style: MapStyle) = updateSettings { copy(style = style) }

    fun clearCache() {
        viewModelScope.launch {
            repository.clear()
            refresh()
        }
    }

    private fun updateSettings(change: MapSettings.() -> MapSettings) {
        val s = _settings.value.change()
        _settings.value = s
        prefs.edit {
            putStringSet("kinds", s.enabledKinds.map { it.key }.toSet())
            putBoolean("cones", s.showCones)
            putString("style", s.style.name)
        }
    }

    private fun loadSettings(): MapSettings {
        val kinds = prefs.getStringSet("kinds", null)
            ?.mapNotNull { CameraKind.fromKey(it) }?.toSet()
            ?: CameraKind.entries.toSet()
        val style = prefs.getString("style", null)
            ?.let { name -> MapStyle.entries.firstOrNull { it.name == name } }
            ?: MapStyle.DARK
        return MapSettings(kinds, prefs.getBoolean("cones", true), style)
    }

    // ---- camera position persistence ----

    fun savedCamera(): SavedCamera? {
        if (!prefs.contains("cam_lat")) return null
        return SavedCamera(
            prefs.getFloat("cam_lat", 0f).toDouble(),
            prefs.getFloat("cam_lon", 0f).toDouble(),
            prefs.getFloat("cam_zoom", 2f).toDouble()
        )
    }

    private fun saveCamera(b: BBox, zoom: Double) {
        prefs.edit {
            putFloat("cam_lat", ((b.south + b.north) / 2).toFloat())
            putFloat("cam_lon", ((b.west + b.east) / 2).toFloat())
            putFloat("cam_zoom", zoom.toFloat())
        }
    }

    // ---- nearby ----

    data class Nearby(val camera: Camera, val distanceM: Double, val bearing: Double)

    /** Cameras sorted by distance from the user, or from the map centre if there is no fix. */
    fun nearby(limit: Int = 100): List<Nearby> {
        val loc = location.value
        val vp = viewport.value
        val (lat, lon) = when {
            loc != null -> loc.latitude to loc.longitude
            vp != null -> (vp.south + vp.north) / 2 to (vp.west + vp.east) / 2
            else -> return emptyList()
        }
        return cameras.value.asSequence()
            .map { Nearby(it, Geo.distance(lat, lon, it.lat, it.lon), Geo.bearing(lat, lon, it.lat, it.lon)) }
            .sortedBy { it.distanceM }
            .take(limit)
            .toList()
    }

    override fun onCleared() {
        locationTracker.stop()
    }

    companion object {
        const val MIN_SCAN_ZOOM = 12.5

        /** How far around you the AR view loads mapped cameras. */
        const val AROUND_M = 300.0
        private val tagsSerializer = MapSerializer(String.serializer(), String.serializer())
        private val USER_AGENT = "SignalVision/${BuildConfig.VERSION_NAME} (Android; OSM camera map)"
    }
}
