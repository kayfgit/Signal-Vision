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
import app.signalvision.data.CountGrid
import app.signalvision.data.Geo
import app.signalvision.data.Sector
import app.signalvision.ui.MapStyle
import kotlin.math.pow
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
import org.maplibre.android.style.expressions.Expression.accumulated
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.exponential
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.match
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.step
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.sum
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
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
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
        fun onSignalTapped(id: String) {}
    }

    /** A logged signal's estimated location on the map. */
    data class SignalMarker(
        val id: String,
        val lat: Double,
        val lon: Double,
        /** Radius of the "probably within" circle, metres. */
        val radiusM: Double,
        val label: String,
        val selected: Boolean,
        /** Only a rough area (not enough walking for a real estimate). */
        val rough: Boolean
    )

    private var style: Style? = null
    private var currentStyle: MapStyle? = null
    private var triedFallback = false

    private var cameras: List<Camera> = emptyList()
    private var countCells: List<CountGrid.Cell> = emptyList()
    private var showCones = true
    private var coneBounds: BBox? = null
    private var selected: Camera? = null
    private var lastLocation: Location? = null
    private var locationEnabled = false
    private var following = false
    private var heatCells: List<app.signalvision.log.HeatCell> = emptyList()
    private var signalMarkers: List<SignalMarker> = emptyList()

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
        map.addOnCameraIdleListener {
            reportViewport()
            pushCones(force = false)
        }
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
            pushSignals()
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

    /** How many cameras the squares not yet loaded hold: drawn like clusters, with their number. */
    fun setCounts(cells: List<CountGrid.Cell>) {
        if (cells === countCells) return
        countCells = cells
        pushCameras()
    }

    /** The selected signal's readings as heat cells, and estimated signal locations. */
    fun setSignals(cells: List<app.signalvision.log.HeatCell>, markers: List<SignalMarker>) {
        if (cells === heatCells && markers == signalMarkers) return
        heatCells = cells
        signalMarkers = markers
        pushSignals()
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

    /** The point under the middle of the map (lat, lon). */
    fun center(): Pair<Double, Double> = map.cameraPosition.target?.let { it.latitude to it.longitude } ?: (0.0 to 0.0)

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

        map.queryRenderedFeatures(box, LAYER_SIG_POINT).firstOrNull()?.getStringProperty("id")?.let {
            listener.onSignalTapped(it)
            return true
        }
        val clusters = map.queryRenderedFeatures(box, LAYER_CLUSTERS)
        if (clusters.isNotEmpty()) {
            val f = clusters.first()
            val geom = f.geometry() as? Point ?: return true
            if (f.hasProperty("cell")) {
                // A count square (half a degree, ~55 km): close enough in to load its cameras.
                moveTo(geom.latitude(), geom.longitude(), maxOf(map.cameraPosition.zoom + 2, 7.5).coerceAtMost(19.0))
                return true
            }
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
        val points = ArrayList<Feature>(cameras.size + countCells.size)
        cameras.mapTo(points) { c ->
            Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply {
                addStringProperty("id", c.id)
                addStringProperty("kind", c.kind.key)
                addBooleanProperty("user", c.isUserAdded)
                addNumberProperty("n", 1)
            }
        }
        countCells.mapTo(points) { c ->
            Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply {
                addBooleanProperty("cell", true)
                addNumberProperty("n", c.count)
            }
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_CAMERAS)?.setGeoJson(FeatureCollection.fromFeatures(points))
        pushCones(force = true)
    }

    /**
     * View cones for the cameras around what's on screen, close in only (they're hidden below zoom
     * [CONES_MIN_ZOOM]): a whole country's worth of cones would be tens of thousands of shapes.
     */
    private fun pushCones(force: Boolean) {
        val s = style ?: return
        val zoomedIn = showCones && map.cameraPosition.zoom >= CONES_MIN_ZOOM - 1
        val view = if (zoomedIn) visibleBox() else null
        val last = coneBounds
        if (!force && view != null && last != null && last.contains(view.south, view.west) && last.contains(view.north, view.east)) return
        if (!force && view == null && last == null) return
        // A margin of a whole screen each way, so small pans don't rebuild them.
        val area = view?.let { BBox(it.south - it.heightDeg, it.west - it.widthDeg, it.north + it.heightDeg, it.east + it.widthDeg) }
        coneBounds = area
        val cones = if (area == null) {
            emptyList()
        } else {
            cameras.filter { area.contains(it.lat, it.lon) }.flatMap { c -> c.directions.map { coneFeature(c, it) } }
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_CONES)?.setGeoJson(FeatureCollection.fromFeatures(cones))
    }

    private fun visibleBox(): BBox {
        val b = map.projection.visibleRegion.latLngBounds
        return BBox(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
    }

    private fun pushSignals() {
        val s = style ?: return
        val cells = heatCells.map { c ->
            Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply {
                addNumberProperty("s", app.signalvision.signals.Finder.strength(c.rssi.toFloat()))
            }
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_HEAT)?.setGeoJson(FeatureCollection.fromFeatures(cells))
        // Cells are a few metres across: size the circles in metres at the cells' latitude.
        val lat = heatCells.firstOrNull()?.lat ?: 0.0
        val metersPerPixelZ0 = 78_271.517 * kotlin.math.cos(Math.toRadians(lat))
        fun px(z: Int) = (HEAT_RADIUS_M / (metersPerPixelZ0 / 2.0.pow(z))).toFloat()
        s.getLayerAs<CircleLayer>(
            LAYER_HEAT
        )?.setProperties(circleRadius(interpolate(exponential(2f), zoom(), stop(10, px(10)), stop(22, px(22)))))

        val points = signalMarkers.map { m ->
            Feature.fromGeometry(Point.fromLngLat(m.lon, m.lat)).apply {
                addStringProperty("id", m.id)
                addStringProperty("label", m.label)
                addBooleanProperty("sel", m.selected)
                addBooleanProperty("rough", m.rough)
            }
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_SIG_POINTS)?.setGeoJson(FeatureCollection.fromFeatures(points))
        val areas = signalMarkers.filter { it.selected || signalMarkers.size == 1 }.map { m ->
            val ring = (0..72).map { i ->
                val (la, lo) = Geo.destination(m.lat, m.lon, i * 5.0, m.radiusM)
                Point.fromLngLat(lo, la)
            }
            Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply { addBooleanProperty("rough", m.rough) }
        }
        s.getSourceAs<GeoJsonSource>(SOURCE_SIG_AREAS)?.setGeoJson(FeatureCollection.fromFeatures(areas))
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
                .foregroundTintColor(Color.WHITE)
                .bearingTintColor(Color.WHITE)
                .accuracyColor(Color.WHITE)
                .accuracyAlpha(0.12f)
                .pulseEnabled(true)
                .pulseColor(Color.WHITE)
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

    private fun kindColor(): Expression = kindMatch(
        CameraKind.entries.map { it.key to Expression.color(it.color.toInt()) },
        Expression.color(CameraKind.UNKNOWN.color.toInt())
    )

    private fun addLayers(s: Style) {
        s.addSource(
            GeoJsonSource(
                SOURCE_CAMERAS,
                FeatureCollection.fromFeatures(emptyList()),
                GeoJsonOptions().withCluster(true).withClusterMaxZoom(15).withClusterRadius(44)
                    // Clusters add up "n": 1 per camera, the count for a square not loaded yet.
                    .withClusterProperty("n", sum(accumulated(), get("n")), get("n"))
            )
        )
        s.addSource(GeoJsonSource(SOURCE_CONES, FeatureCollection.fromFeatures(emptyList())))
        s.addSource(GeoJsonSource(SOURCE_SELECTED, FeatureCollection.fromFeatures(emptyList())))

        // Signal log: heat cells under everything else.
        s.addSource(GeoJsonSource(SOURCE_HEAT, FeatureCollection.fromFeatures(emptyList())))
        s.addSource(GeoJsonSource(SOURCE_SIG_AREAS, FeatureCollection.fromFeatures(emptyList())))
        s.addSource(GeoJsonSource(SOURCE_SIG_POINTS, FeatureCollection.fromFeatures(emptyList())))
        s.addLayer(
            CircleLayer(LAYER_HEAT, SOURCE_HEAT).withProperties(
                circleColor(
                    interpolate(
                        linear(),
                        get("s"),
                        stop(0f, Expression.color("#CCE0F2".toColorInt())),
                        stop(0.33f, Expression.color("#64D2FF".toColorInt())),
                        stop(0.66f, Expression.color("#30D158".toColorInt())),
                        stop(1f, Expression.color("#FFD60A".toColorInt()))
                    )
                ),
                circleRadius(6f),
                circleBlur(0.7f),
                circleOpacity(0.8f)
            )
        )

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

        val unclustered = all(not(has("point_count")), not(has("cell")))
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
                // Cameras you added get a white ring.
                circleStrokeColor(
                    Expression.switchCase(get("user"), Expression.color(Color.WHITE), Expression.color("#000000".toColorInt()))
                ),
                circleStrokeWidth(Expression.switchCase(get("user"), literal(2.5f), literal(1.5f)))
            ).withFilter(unclustered)
        )

        val clustered = Expression.any(has("point_count"), has("cell"))
        s.addLayer(
            CircleLayer(LAYER_CLUSTERS_GLOW, SOURCE_CAMERAS).withProperties(
                circleColor("#FFFFFF".toColorInt()),
                circleRadius(step(get("n"), literal(22f), stop(10, 27f), stop(50, 33f), stop(200, 40f), stop(5000, 46f))),
                circleBlur(1f),
                circleOpacity(0.35f)
            ).withFilter(clustered)
        )
        s.addLayer(
            CircleLayer(LAYER_CLUSTERS, SOURCE_CAMERAS).withProperties(
                circleColor("#000000".toColorInt()),
                circleOpacity(0.85f),
                circleRadius(step(get("n"), literal(14f), stop(10, 17f), stop(50, 21f), stop(200, 25f), stop(5000, 29f))),
                circleStrokeColor("#FFFFFF".toColorInt()),
                circleStrokeWidth(2f)
            ).withFilter(clustered)
        )
        s.addLayer(
            SymbolLayer(LAYER_CLUSTER_COUNT, SOURCE_CAMERAS).withProperties(
                textField(abbreviated(get("n"))),
                textFont(arrayOf("Noto Sans Regular")),
                textSize(12f),
                textColor("#FFFFFF".toColorInt()),
                textAllowOverlap(true),
                textIgnorePlacement(true)
            ).withFilter(clustered)
        )

        val signal = "#FF375F".toColorInt()
        s.addLayer(
            FillLayer(LAYER_SIG_AREA_FILL, SOURCE_SIG_AREAS).withProperties(
                fillColor(signal),
                fillOpacity(Expression.switchCase(get("rough"), literal(0.06f), literal(0.14f)))
            )
        )
        // Solid outline for an estimate, dashed for a rough area.
        s.addLayer(
            LineLayer(LAYER_SIG_AREA_LINE, SOURCE_SIG_AREAS).withProperties(
                lineColor(signal),
                lineWidth(1.5f),
                lineOpacity(0.8f)
            ).withFilter(Expression.eq(get("rough"), literal(false)))
        )
        s.addLayer(
            LineLayer(LAYER_SIG_AREA_DASH, SOURCE_SIG_AREAS).withProperties(
                lineColor(signal),
                lineWidth(1.5f),
                lineOpacity(0.8f),
                lineDasharray(arrayOf(2f, 2f))
            ).withFilter(Expression.eq(get("rough"), literal(true)))
        )
        s.addLayer(
            CircleLayer(LAYER_SIG_POINT, SOURCE_SIG_POINTS).withProperties(
                circleColor(Expression.switchCase(get("sel"), Expression.color(signal), Expression.color("#000000".toColorInt()))),
                circleRadius(Expression.switchCase(get("sel"), literal(7f), literal(5f))),
                circleStrokeColor(signal),
                circleStrokeWidth(2f)
            )
        )
        s.addLayer(
            SymbolLayer(LAYER_SIG_LABEL, SOURCE_SIG_POINTS).withProperties(
                textField(get("label")),
                textFont(arrayOf("Noto Sans Regular")),
                textSize(11f),
                textColor(signal),
                textHaloColor("#000000".toColorInt()),
                textHaloWidth(1.5f),
                textOffset(arrayOf(0f, 1.3f)),
                textAnchor(Property.TEXT_ANCHOR_TOP)
            )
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
        private const val CONES_MIN_ZOOM = 15.0

        /** 999, 1.2k, 16k: like MapLibre's point_count_abbreviated, for the summed "n". */
        internal fun abbreviated(n: Expression): Expression = Expression.switchCase(
            Expression.gte(n, literal(10_000)),
            Expression.concat(Expression.toString(Expression.round(Expression.division(n, literal(1000)))), literal("k")),
            Expression.gte(n, literal(1000)),
            Expression.concat(
                Expression.toString(Expression.division(Expression.round(Expression.division(n, literal(100))), literal(10))),
                literal("k")
            ),
            Expression.toString(n)
        )
        private const val SOURCE_SELECTED = "sv-selected"
        private const val LAYER_CONES_FILL = "sv-cones-fill"
        private const val LAYER_CONES_LINE = "sv-cones-line"
        private const val LAYER_GLOW = "sv-glow"
        private const val LAYER_POINTS = "sv-points"
        private const val LAYER_CLUSTERS_GLOW = "sv-clusters-glow"
        private const val LAYER_CLUSTERS = "sv-clusters"
        private const val LAYER_CLUSTER_COUNT = "sv-cluster-count"
        private const val LAYER_SELECTED = "sv-selected"
        private const val SOURCE_HEAT = "sv-heat"
        private const val SOURCE_SIG_AREAS = "sv-sig-areas"
        private const val SOURCE_SIG_POINTS = "sv-sig-points"
        private const val LAYER_HEAT = "sv-heat"
        private const val LAYER_SIG_AREA_FILL = "sv-sig-area-fill"
        private const val LAYER_SIG_AREA_LINE = "sv-sig-area-line"
        private const val LAYER_SIG_AREA_DASH = "sv-sig-area-dash"
        private const val LAYER_SIG_POINT = "sv-sig-point"
        private const val LAYER_SIG_LABEL = "sv-sig-label"

        /** Heat cells are 4 m squares; circles a bit bigger overlap into a smooth patch. */
        private const val HEAT_RADIUS_M = 3.5
    }
}

/** `["match", ["get", "kind"], key1, out1, …, fallback]`: picks a per-kind style value. */
internal fun kindMatch(outputs: List<Pair<String, Expression>>, fallback: Expression): Expression {
    // The (input, default, vararg Stop) overload puts the default last, where the style spec wants it.
    // Spreading bare Expressions picks match(vararg Expression) instead, which leaves the default in a
    // label slot: MapLibre rejects that expression and draws every camera in its default black.
    val stops = outputs.map { (key, out) -> stop(key, out) }
    return match(get("kind"), fallback, *stops.toTypedArray())
}
