package app.signalvision.ui.ar

import app.signalvision.ar.ArMath
import app.signalvision.ar.FitProblem
import app.signalvision.ar.Reading
import app.signalvision.ar.SignalField
import app.signalvision.ar.SignalTrail
import app.signalvision.ar.SourceModel
import app.signalvision.signals.Finder
import app.signalvision.signals.RssiSample
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    val surfaces: Int = 0,
    /** What's still needed before the source can be estimated, or null once it is. */
    val problem: FitProblem? = FitProblem.TOO_FEW_READINGS,
    /** How closely the estimate matches the readings (dB), once there is one. */
    val fitErrorDb: Float? = null,
    val live: RssiSample? = null
)

/**
 * Glue between ARCore frames (GL thread) and the signal readings. Each new reading of the tracked
 * signal is stored where the phone was; about once a second the readings are fitted in the background
 * to estimate where the signal comes from, and the result ([field]) colours the surface dots.
 */
class ArState(private val latest: (String) -> RssiSample?) : SurfaceColours {

    private val trail = SignalTrail()
    private val _overlay = MutableStateFlow(ArOverlay())
    val overlay: StateFlow<ArOverlay> = _overlay.asStateFlow()

    private val _targetId = MutableStateFlow<String?>(null)
    val targetId: StateFlow<String?> = _targetId.asStateFlow()

    private val _showReadings = MutableStateFlow(false)
    val showReadings: StateFlow<Boolean> = _showReadings.asStateFlow()

    @Volatile override var field: SignalField = SignalField.EMPTY
        private set

    @Volatile private var problem: FitProblem? = FitProblem.TOO_FEW_READINGS

    private val fitter = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ar-source-fit").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }
    private val fitting = AtomicBoolean(false)

    /** Bumped on every clear, so a fit that started before it is thrown away. */
    private val generation = AtomicInteger()

    // GL thread only.
    private var lastSampleMs = Long.MIN_VALUE
    private var readingsChanged = false
    private var lastFitMs = 0L

    fun setTarget(id: String?) {
        if (id == _targetId.value) return
        _targetId.value = id
        clear()
    }

    fun toggleReadings() {
        _showReadings.value = !_showReadings.value
    }

    /** Forgets the readings. Also needed when a new AR session starts: its world coordinates don't match. */
    fun clear() {
        generation.incrementAndGet()
        trail.clear()
        field = SignalField.EMPTY
        problem = FitProblem.TOO_FEW_READINGS
        lastSampleMs = Long.MIN_VALUE
        readingsChanged = false
    }

    fun close() {
        fitter.shutdownNow()
    }

    fun onFrame(f: ArFrame) {
        val id = _targetId.value
        val sample = id?.let(latest)
        if (!f.tracking) {
            _overlay.value = _overlay.value.copy(tracking = false, hint = f.hint, orbs = emptyList(), source = null, live = sample)
            return
        }
        if (sample != null && sample.timeMs > lastSampleMs) {
            lastSampleMs = sample.timeMs
            // The orb is drawn a little in front of and below the phone, so it's visible right away.
            val display = f.position + f.forward * ORB_AHEAD_M - f.up * ORB_BELOW_M
            trail.add(f.position, display, sample.rssi, sample.timeMs)
            readingsChanged = true
        }
        val now = System.currentTimeMillis()
        if (readingsChanged && now - lastFitMs >= FIT_INTERVAL_MS && fitting.compareAndSet(false, true)) {
            readingsChanged = false
            lastFitMs = now
            startFit()
        }

        val w = f.width.toFloat()
        val h = f.height.toFloat()
        val orbs = if (!_showReadings.value) {
            emptyList()
        } else {
            trail.orbs().mapNotNull { o ->
                val p = ArMath.project(o.position, f.view, f.proj, w, h) ?: return@mapNotNull null
                if (p.depth < MIN_DEPTH_M) return@mapNotNull null
                OrbOnScreen(p.x, p.y, ArMath.screenRadius(ORB_RADIUS_M, p.depth, f.proj, h), Finder.strength(o.rssi.toFloat()), p.depth)
            }.sortedByDescending { it.depth } // far ones first, near ones drawn on top
        }

        val fit = field.fit
        val source = fit?.let { s ->
            val distance = s.position.distanceTo(f.position)
            val on = ArMath.project(s.position, f.view, f.proj, w, h)
            if (on != null && on.x in 0f..w && on.y in 0f..h) {
                SourceOnScreen(on.x, on.y, true, 0f, distance)
            } else {
                ArMath.edge(s.position, f.view, f.proj, w, h, EDGE_INSET_PX)?.let { e ->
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
            surfaces = f.surfaces,
            problem = problem,
            fitErrorDb = fit?.rmsDb,
            live = sample
        )
    }

    private fun startFit() {
        val readings = trail.orbs().map { Reading(it.measuredAt, it.rssi) }
        val gen = generation.get()
        try {
            fitter.execute {
                try {
                    val problem = SourceModel.problem(readings)
                    val fit = if (problem == null) SourceModel.fit(readings) else null
                    if (gen == generation.get()) {
                        this.problem = problem
                        field = SignalField(fit, readings)
                    }
                } finally {
                    fitting.set(false)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            fitting.set(false) // closed
        }
    }

    companion object {
        const val ORB_AHEAD_M = 0.6f
        const val ORB_BELOW_M = 0.15f
        const val ORB_RADIUS_M = 0.06f
        const val MIN_DEPTH_M = 0.15f
        const val EDGE_INSET_PX = 90f
        const val FIT_INTERVAL_MS = 1000L
    }
}
