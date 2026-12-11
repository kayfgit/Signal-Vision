package app.signalvision.ui.ar

import app.signalvision.ar.ArMath
import app.signalvision.ar.GeoAnchor
import app.signalvision.ar.SignalTrail
import app.signalvision.ar.Vec3
import app.signalvision.locate.LocateEstimate
import app.signalvision.signals.Finder
import app.signalvision.signals.RssiSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the AR view can show; each can be switched on and off. */
enum class ArLayer(val label: String, val detail: String) {
    GLOW("Signal glow", "Black and white, with the likely source in colour"),
    READINGS("Readings", "An orb where each reading was taken"),
    CAMERAS("Mapped cameras", "Cameras up to 150 m away, placed by GPS and compass"),
    LOGGED("Logged signals", "Where recorded signals probably are"),
    IR("IR lights", "Night-vision LEDs the camera can see"),
    CELL("Cell signal", "Mobile network strength");

    companion object {
        val DEFAULT = setOf(GLOW, CAMERAS, LOGGED, CELL)
    }
}

/** A real-world place to show in the AR view: a mapped camera or a logged signal's estimate. */
data class GeoItem(
    val id: String,
    val lat: Double,
    val lon: Double,
    val label: String,
    val color: Long,
    val heightM: Float,
    val layer: ArLayer
)

/** A [GeoItem] on screen. [scale] is 1 nearby, smaller further away. */
data class GeoMarker(
    val x: Float,
    val y: Float,
    val label: String,
    val color: Long,
    val distanceM: Float,
    val scale: Float,
    val layer: ArLayer
)

/** One reading orb, ready to draw. */
data class OrbOnScreen(val x: Float, val y: Float, val radius: Float, val strength: Float, val depth: Float)

/** The estimated source, either on screen or as an arrow at the edge. */
data class SourceOnScreen(val x: Float, val y: Float, val onScreen: Boolean, val angle: Float, val distanceMeters: Float)

data class ArOverlay(
    val tracking: Boolean = false,
    val hint: String? = "Starting the camera…",
    val orbs: List<OrbOnScreen> = emptyList(),
    val source: SourceOnScreen? = null,
    val readings: Int = 0,
    val live: RssiSample? = null,
    val geoMarkers: List<GeoMarker> = emptyList(),
    /** How the map layers are doing (waiting for GPS, calibrating the compass, how many are around). */
    val geoStatus: String? = null,
    val irSpots: List<IrSpot> = emptyList()
)

/**
 * Glue between ARCore frames (GL thread) and the signal readings for the AR view's overlay: the reading
 * orbs, the marker on the estimated source ([estimate], from the same locator as the Locate mode, which
 * also drives the glow) and the GPS-placed cameras and logged signals.
 */
class ArState(private val latest: (String) -> RssiSample?, private val estimate: () -> LocateEstimate?) {

    private val trail = SignalTrail()
    private val _overlay = MutableStateFlow(ArOverlay())
    val overlay: StateFlow<ArOverlay> = _overlay.asStateFlow()

    private val _targetId = MutableStateFlow<String?>(null)
    val targetId: StateFlow<String?> = _targetId.asStateFlow()

    private val _layers = MutableStateFlow(ArLayer.DEFAULT)
    val layers: StateFlow<Set<ArLayer>> = _layers.asStateFlow()

    /** Ties GPS and compass to the AR world, for the camera and logged-signal layers. */
    private val geo = GeoAnchor()

    @Volatile private var geoItems: List<GeoItem> = emptyList()

    /** Phone pose of the last tracked frame (null while not tracking), for pairing with GPS and compass. */
    @Volatile private var lastPosition: Vec3? = null

    @Volatile private var lastForward: Vec3? = null

    // GL thread only.
    private var lastSampleMs = Long.MIN_VALUE

    fun setTarget(id: String?) {
        if (id == _targetId.value) return
        _targetId.value = id
        clear()
    }

    fun toggle(layer: ArLayer) {
        _layers.value = if (layer in _layers.value) _layers.value - layer else _layers.value + layer
    }

    fun setGeoItems(items: List<GeoItem>) {
        geoItems = items
    }

    /** A compass reading (true north, degrees) of where the camera points. */
    fun onHeading(deg: Float) {
        val f = lastForward ?: return
        geo.addHeading(deg, f)
    }

    /** A GPS fix. */
    fun onLocation(lat: Double, lon: Double, accuracyM: Float) {
        val p = lastPosition ?: return
        geo.addFix(lat, lon, accuracyM, p, System.currentTimeMillis())
    }

    /** A new AR session: its world doesn't match the old one, so readings and the GPS/compass tie are dropped. */
    fun resetWorld() {
        clear()
        geo.clear()
    }

    /** Forgets the readings. Also needed when a new AR session starts: its world coordinates don't match. */
    fun clear() {
        trail.clear()
        lastSampleMs = Long.MIN_VALUE
    }

    fun onFrame(f: ArFrame) {
        val id = _targetId.value
        val sample = id?.let(latest)
        if (!f.tracking) {
            lastPosition = null
            lastForward = null
            _overlay.value = _overlay.value.copy(
                tracking = false,
                hint = f.hint,
                orbs = emptyList(),
                source = null,
                live = sample,
                geoMarkers = emptyList(),
                irSpots = f.irSpots
            )
            return
        }
        lastPosition = f.position
        lastForward = f.forward
        val layers = _layers.value
        if (sample != null && sample.timeMs > lastSampleMs) {
            lastSampleMs = sample.timeMs
            // The orb is drawn a little in front of and below the phone, so it's visible right away.
            val display = f.position + f.forward * ORB_AHEAD_M - f.up * ORB_BELOW_M
            trail.add(f.position, display, sample.rssi, sample.timeMs)
        }

        val w = f.width.toFloat()
        val h = f.height.toFloat()
        val orbs = if (ArLayer.READINGS !in layers) {
            emptyList()
        } else {
            trail.orbs().mapNotNull { o ->
                val p = ArMath.project(o.position, f.view, f.proj, w, h) ?: return@mapNotNull null
                if (p.depth < MIN_DEPTH_M) return@mapNotNull null
                OrbOnScreen(p.x, p.y, ArMath.screenRadius(ORB_RADIUS_M, p.depth, f.proj, h), Finder.strength(o.rssi.toFloat()), p.depth)
            }.sortedByDescending { it.depth } // far ones first, near ones drawn on top
        }

        val source = estimate()?.takeIf { ArLayer.GLOW in layers || ArLayer.READINGS in layers }?.let { e ->
            // The most likely spot, not the median: that can sit between two likely spots.
            val at = e.marker
            val distance = at.distanceTo(f.position)
            val on = ArMath.project(at, f.view, f.proj, w, h)
            if (on != null && on.x in 0f..w && on.y in 0f..h) {
                SourceOnScreen(on.x, on.y, true, 0f, distance)
            } else {
                ArMath.edge(at, f.view, f.proj, w, h, EDGE_INSET_PX)?.let { e ->
                    SourceOnScreen(e.x, e.y, false, e.angleRadians, distance)
                }
            }
        }
        _overlay.value = ArOverlay(
            tracking = true,
            hint = null,
            orbs = orbs,
            source = source,
            readings = trail.size(),
            live = sample,
            geoMarkers = geo(f, layers, w, h),
            geoStatus = geoStatus(layers),
            irSpots = f.irSpots
        )
    }

    private var inRange = emptyMap<ArLayer, Int>()

    private fun geo(f: ArFrame, layers: Set<ArLayer>, w: Float, h: Float): List<GeoMarker> {
        val items = geoItems.filter { it.layer in layers }
        if (items.isEmpty()) {
            inRange = emptyMap()
            return emptyList()
        }
        val ground = f.position.y - PHONE_HEIGHT_M
        val counts = mutableMapOf<ArLayer, Int>()
        val markers = ArrayList<GeoMarker>()
        for (item in items) {
            val p = geo.toWorld(item.lat, item.lon, ground + item.heightM) ?: break
            val d = kotlin.math.hypot(p.x - f.position.x, p.z - f.position.z)
            if (d > GEO_RANGE_M) continue
            counts[item.layer] = (counts[item.layer] ?: 0) + 1
            val s = ArMath.project(p, f.view, f.proj, w, h) ?: continue
            if (s.x !in 0f..w || s.y !in 0f..h) continue
            val scale = (1f - (d - NEAR_M) / (GEO_RANGE_M - NEAR_M) * 0.5f).coerceIn(0.5f, 1f)
            markers += GeoMarker(s.x, s.y, item.label, item.color, d, scale, item.layer)
        }
        inRange = counts
        return markers.sortedByDescending { it.distanceM }
    }

    private fun geoStatus(layers: Set<ArLayer>): String? {
        if (ArLayer.CAMERAS !in layers && ArLayer.LOGGED !in layers) return null
        if (geo.fixCount == 0) return "Waiting for GPS…"
        val spread = geo.headingSpreadDeg ?: return "Calibrating compass…"
        val parts = buildList {
            if (ArLayer.CAMERAS in layers) add(plural(inRange[ArLayer.CAMERAS] ?: 0, "camera"))
            if (ArLayer.LOGGED in layers) add(plural(inRange[ArLayer.LOGGED] ?: 0, "signal"))
        }
        val base = parts.joinToString(" · ")
        return if (spread > UNSTEADY_COMPASS_DEG) "$base · compass unsteady, wave in a figure 8" else "$base nearby"
    }

    private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    companion object {
        const val ORB_AHEAD_M = 0.6f
        const val ORB_BELOW_M = 0.15f
        const val ORB_RADIUS_M = 0.06f
        const val MIN_DEPTH_M = 0.15f
        const val EDGE_INSET_PX = 90f

        /** How far away mapped cameras and logged signals are shown. */
        const val GEO_RANGE_M = 150f
        const val NEAR_M = 10f

        /** Assumed height of the phone above the ground while you hold it. */
        const val PHONE_HEIGHT_M = 1.4f
        const val UNSTEADY_COMPASS_DEG = 25f
    }
}
