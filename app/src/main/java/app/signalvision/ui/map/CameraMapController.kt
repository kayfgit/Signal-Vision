package app.signalvision.ui.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import android.location.Location
import androidx.core.graphics.toColorInt
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.signalvision.data.BBox
import app.signalvision.data.Camera
import app.signalvision.data.CameraKind
import app.signalvision.data.Geo
import app.signalvision.data.Sector
import app.signalvision.ui.MapStyle
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.match
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.step
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleBlur
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

/**
 * Owns everything drawn on the MapLibre map. Survives style changes by re-adding its
 * sources and layers whenever a new style finishes loading.
 */
class CameraMapController(
    private val context: Context,
    private val mapView: MapView,
    private val map: MapLibreMap,
    private val listener: Listener
) {
    interface Listener {
        fun onViewportChanged(bbox: BBox, zoom: Double)
        fun onCameraTapped(id: String)
        fun onEmptyTap()
        fun onFollowModeChanged(isFollowing: Boolean)
    }

    private var style: Style? = null
    private var currentStyle: MapStyle? = null
    private var triedFallback = false

    private var cameras: List<Camera> = emptyList()
    private var showCones = true
    private var selected: Camera? = null
    private var lastLocation: Location? = null
    private var locationEnabled = false
    private var following = false

    init {
        map.uiSettings.apply {
            isCompassEnabled = true
            isRotateGesturesEnabled = true
            isTiltGesturesEnabled = false
            isAttributionEnabled = true
            isLogoEnabled = false
        }
        applyInsets(0, 0)
        // The app draws edge-to-edge: keep the compass below the HUD and the attribution
        // button above the navigation bar.
        ViewCompat.setOnApplyWindowInsetsListener(mapView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            applyInsets(bars.top, bars.bottom)
            insets
        }
        map.addOnCameraIdleListener { reportViewport() }
        map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: org.maplibre.android.gestures.MoveGestureDetector) {
                if (following) setFollowing(false)
            }
            override fun onMove(detector: org.maplibre.android.gestures.MoveGestureDetector) = Unit
            override fun onMoveEnd(detector: org.maplibre.android.gestures.MoveGestureDetector) = Unit
        })
        map.addOnMapClickListener { handleClick(it) }
        mapView.addOnDidFailLoadingMapListener {
            // A style URL can disappear or be blocked; fall back to the maintained default.
            if (!triedFallback && currentStyle != MapStyle.STREETS) {
                triedFallback = true
                loadStyle(MapStyle.STREETS, isFallback = true)
            }
        }
    }

    private fun applyInsets(top: Int, bottom: Int) {
        map.uiSettings.setCompassMargins(0, top + dp(96), dp(16), 0)
        map.uiSettings.setAttributionMargins(dp(8), 0, 0, bottom + dp(8))
    }

    fun setMapStyle(mapStyle: MapStyle) {
        if (mapStyle == currentStyle) return
        triedFallback = false
        loadStyle(mapStyle, isFallback = false)
    }

    private fun loadStyle(mapStyle: MapStyle, isFallback: Boolean) {
        if (!isFallback) currentStyle = mapStyle
        style = null
        map.setStyle(Style.Builder().fromUri(mapStyle.url)) { loaded ->
            style = loaded
            addLayers(loaded)
            pushCameras()
            pushSelection()
            if (locationEnabled || lastLocation != null) {
                locationEnabled = true
                activateLocation(loaded)
            }
        }
    }

    // ---- data in ----

    fun setCameras(list: List<Camera>, cones: Boolean) {
        if (list === cameras && cones == showCones) return
        cameras = list
        showCones = cones
        pushCameras()
    }

    fun setSelected(camera: Camera?) {
        selected = camera
        pushSelection()
    }

    fun setLocation(location: Location?) {
        lastLocation = location
        val s = style ?: return
        if (location == null) return
        if (!locationEnabled) {
            locationEnabled = true
            activateLocation(s)
        }
        runCatching { map.locationComponent.forceLocationUpdate(location) }
    }

    // ---- camera moves ----

    fun moveTo(lat: Double, lon: Double, zoom: Double, animate: Boolean = true) {
        val position = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
        val update = CameraUpdateFactory.newCameraPosition(position)
        if (animate) map.animateCamera(update, 900) else map.moveCamera(update)
    }

    fun flyToCamera(c: Camera) {
        moveTo(c.lat, c.lon, maxOf(map.cameraPosition.zoom, 17.0))
    }

    /** Centers on the user and keeps following until the map is dragged. */
    fun followUser() {
        val loc = lastLocation ?: return
        if (locationEnabled) {
            runCatching {
                map.locationComponent.setCameraMode(
                    CameraMode.TRACKING,
                    900L,
                    maxOf(map.cameraPosition.zoom, 16.5),
                    null,
                    null,
                    null
                )
            }.onFailure { moveTo(loc.latitude, loc.longitude, maxOf(map.cameraPosition.zoom, 16.5)) }
        } else {
            moveTo(loc.latitude, loc.longitude, maxOf(map.cameraPosition.zoom, 16.5))
        }
        setFollowing(true)
    }

    private fun setFollowing(value: Boolean) {
        following = value
        if (!value && locationEnabled) runCatching { map.locationComponent.cameraMode = CameraMode.NONE }
        listener.onFollowModeChanged(value)
    }

    // ---- internals ----

    private fun reportViewport() {
        val bounds = map.projection.visibleRegion.latLngBounds
        listener.onViewportChanged(
            BBox(bounds.latitudeSouth, bounds.longitudeWest, bounds.latitudeNorth, bounds.longitudeEast),
            map.cameraPosition.zoom
        )
    }

    private fun handleClick(point: LatLng): Boolean {
        val screen: PointF = map.projection.toScreenLocation(point)
        val r = dp(22).toFloat()
        val box = RectF(screen.x - r, screen.y - r, screen.x + r, screen.y + r)

        val clusters = map.queryRenderedFeatures(box, LAYER_CLUSTERS)
        if (clusters.isNotEmpty()) {
            val f = clusters.first()
            val geom = f.geometry() as? Point ?: return true
            val source = style?.getSourceAs<GeoJsonSource>(SOURCE_CAMERAS)
            val targetZoom = runCatching { source?.getClusterExpansionZoom(f)?.toDouble() }.getOrNull()
                ?: (map.cameraPosition.zoom + 2)
            moveTo(geom.latitude(), geom.longitude(), targetZoom.coerceAtMost(19.0))
            return true
        }
        val hits = map.queryRenderedFeatures(box, LAYER_POINTS)
        val nearest = hits.minByOrNull { f ->
            val p = f.geometry() as? Point ?: return@minByOrNull Double.MAX_VALUE
            val s = map.projection.toScreenLocation(LatLng(p.latitude(), p.longitude()))
            ((s.x - screen.x) * (s.x - screen.x) + (s.y - screen.y) * (s.y - screen.y)).toDouble()
        }
        val id = nearest?.getStringProperty("id")
        if (id != null) listener.onCameraTapped(id) else listener.onEmptyTap()
        return true
    }

    private fun pushCameras() {
        val s = style ?: return
        val points = cameras.map { c ->
            Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply {
                addStringProperty("id", c.id)
                addStringProperty("kind", c.kind.key)
            }
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_CAMERAS)?.setGeoJson(FeatureCollection.fromFeatures(points))

        val cones = if (showCones) cameras.flatMap { c -> c.directions.map { coneFeature(c, it) } } else emptyList()
        s.getSourceAs<GeoJsonSource>(SOURCE_CONES)?.setGeoJson(FeatureCollection.fromFeatures(cones))
    }

    private fun pushSelection() {
        val s = style ?: return
        val c = selected
        val fc = if (c == null) {
            FeatureCollection.fromFeatures(emptyList())
        } else {
            FeatureCollection.fromFeature(
                Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply { addStringProperty("kind", c.kind.key) }
            )
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_SELECTED)?.setGeoJson(fc)
    }

    private fun coneFeature(c: Camera, sector: Sector): Feature {
        val radius = coneRadius(c.kind)
        val ring = mutableListOf<Point>()
        if (sector.width >= 360.0) {
            for (i in 0..72) {
                val (la, lo) = Geo.destination(c.lat, c.lon, i * 5.0, radius)
                ring += Point.fromLngLat(lo, la)
            }
        } else {
            ring += Point.fromLngLat(c.lon, c.lat)
            val start = sector.center - sector.width / 2
            val steps = maxOf(4, (sector.width / 5).toInt())
            for (i in 0..steps) {
                val (la, lo) = Geo.destination(c.lat, c.lon, start + sector.width * i / steps, radius)
                ring += Point.fromLngLat(lo, la)
            }
            ring += Point.fromLngLat(c.lon, c.lat)
        }
        return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply {
            addStringProperty("kind", c.kind.key)
        }
    }

    private fun coneRadius(kind: CameraKind) = when (kind) {
        CameraKind.ALPR -> 45.0
        CameraKind.SPEED -> 60.0
        CameraKind.PTZ -> 30.0
        else -> 32.0
    }

    @SuppressLint("MissingPermission")
    private fun activateLocation(s: Style) {
        runCatching {
            val options = LocationComponentOptions.builder(context)
                .foregroundTintColor("#00F0FF".toColorInt())
                .bearingTintColor("#00F0FF".toColorInt())
                .accuracyColor("#00F0FF".toColorInt())
                .accuracyAlpha(0.12f)
                .pulseEnabled(true)
                .pulseColor("#00F0FF".toColorInt())
                .build()
            val component = map.locationComponent
            component.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, s)
                    .locationComponentOptions(options)
                    .useDefaultLocationEngine(false)
                    .build()
            )
            component.isLocationComponentEnabled = true
            component.renderMode = RenderMode.COMPASS
            component.cameraMode = if (following) CameraMode.TRACKING else CameraMode.NONE
            lastLocation?.let { component.forceLocationUpdate(it) }
        }
    }

    private fun kindColor(): Expression {
        val stops = CameraKind.entries.flatMap { listOf(literal(it.key), Expression.color(it.color.toInt())) }
        return match(get("kind"), Expression.color(CameraKind.UNKNOWN.color.toInt()), *stops.toTypedArray())
    }

    private fun addLayers(s: Style) {
        s.addSource(
            GeoJsonSource(
                SOURCE_CAMERAS,
                FeatureCollection.fromFeatures(emptyList()),
                GeoJsonOptions().withCluster(true).withClusterMaxZoom(15).withClusterRadius(44)
            )
        )
        s.addSource(GeoJsonSource(SOURCE_CONES, FeatureCollection.fromFeatures(emptyList())))
        s.addSource(GeoJsonSource(SOURCE_SELECTED, FeatureCollection.fromFeatures(emptyList())))

        val color = kindColor()

        s.addLayer(
            FillLayer(LAYER_CONES_FILL, SOURCE_CONES).withProperties(
                fillColor(color),
                fillOpacity(interpolate(linear(), zoom(), stop(15, 0.0f), stop(16, 0.16f), stop(19, 0.22f)))
            ).apply { minZoom = 15f }
        )
        s.addLayer(
            LineLayer(LAYER_CONES_LINE, SOURCE_CONES).withProperties(
                lineColor(color),
                lineWidth(1.2f),
                lineOpacity(interpolate(linear(), zoom(), stop(15, 0.0f), stop(16, 0.55f)))
            ).apply { minZoom = 15f }
        )

        val unclustered = not(has("point_count"))
        s.addLayer(
            CircleLayer(LAYER_GLOW, SOURCE_CAMERAS).withProperties(
                circleColor(color),
                circleRadius(interpolate(linear(), zoom(), stop(10, 6f), stop(16, 13f), stop(19, 20f))),
                circleBlur(1f),
                circleOpacity(0.55f)
            ).withFilter(unclustered)
        )
        s.addLayer(
            CircleLayer(LAYER_POINTS, SOURCE_CAMERAS).withProperties(
                circleColor(color),
                circleRadius(interpolate(linear(), zoom(), stop(10, 2.5f), stop(16, 5.5f), stop(19, 8f))),
                circleStrokeColor("#0A0E14".toColorInt()),
                circleStrokeWidth(1.5f)
            ).withFilter(unclustered)
        )

        val clustered = has("point_count")
        s.addLayer(
            CircleLayer(LAYER_CLUSTERS_GLOW, SOURCE_CAMERAS).withProperties(
                circleColor("#00F0FF".toColorInt()),
                circleRadius(step(get("point_count"), literal(22f), stop(10, 27f), stop(50, 33f), stop(200, 40f))),
                circleBlur(1f),
                circleOpacity(0.35f)
            ).withFilter(clustered)
        )
        s.addLayer(
            CircleLayer(LAYER_CLUSTERS, SOURCE_CAMERAS).withProperties(
                circleColor("#0A0E14".toColorInt()),
                circleOpacity(0.85f),
                circleRadius(step(get("point_count"), literal(14f), stop(10, 17f), stop(50, 21f), stop(200, 25f))),
                circleStrokeColor("#00F0FF".toColorInt()),
                circleStrokeWidth(2f)
            ).withFilter(clustered)
        )
        s.addLayer(
            SymbolLayer(LAYER_CLUSTER_COUNT, SOURCE_CAMERAS).withProperties(
                textField(Expression.toString(get("point_count_abbreviated"))),
                textFont(arrayOf("Noto Sans Regular")),
                textSize(12f),
                textColor("#00F0FF".toColorInt()),
                textAllowOverlap(true),
                textIgnorePlacement(true)
            ).withFilter(clustered)
        )

        s.addLayer(
            CircleLayer(LAYER_SELECTED, SOURCE_SELECTED).withProperties(
                circleColor(Color.TRANSPARENT),
                circleRadius(interpolate(linear(), zoom(), stop(10, 10f), stop(16, 15f), stop(19, 20f))),
                circleStrokeColor(Color.WHITE),
                circleStrokeOpacity(0.95f),
                circleStrokeWidth(2.5f),
                visibility(Property.VISIBLE)
            )
        )
    }

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val SOURCE_CAMERAS = "sv-cameras"
        private const val SOURCE_CONES = "sv-cones"
        private const val SOURCE_SELECTED = "sv-selected"
        private const val LAYER_CONES_FILL = "sv-cones-fill"
        private const val LAYER_CONES_LINE = "sv-cones-line"
        private const val LAYER_GLOW = "sv-glow"
        private const val LAYER_POINTS = "sv-points"
        private const val LAYER_CLUSTERS_GLOW = "sv-clusters-glow"
        private const val LAYER_CLUSTERS = "sv-clusters"
        private const val LAYER_CLUSTER_COUNT = "sv-cluster-count"
        private const val LAYER_SELECTED = "sv-selected"
    }
}
