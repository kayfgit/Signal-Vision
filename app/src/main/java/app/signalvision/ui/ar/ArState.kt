package app.signalvision.ui.ar

import app.signalvision.ar.ArMath
import app.signalvision.ar.SignalTrail
import app.signalvision.signals.Finder
import app.signalvision.signals.RssiSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One orb, ready to draw. */
data class OrbOnScreen(val x: Float, val y: Float, val radius: Float, val strength: Float, val depth: Float)

/** The signal peak, either on screen or as an arrow at the edge. */
data class PeakOnScreen(val x: Float, val y: Float, val onScreen: Boolean, val angle: Float, val rssi: Int, val distanceMeters: Float)

data class ArOverlay(
    val tracking: Boolean = false,
    val hint: String? = "Starting the camera…",
    val orbs: List<OrbOnScreen> = emptyList(),
    val peak: PeakOnScreen? = null,
    val orbCount: Int = 0,
    val live: RssiSample? = null
)

/**
 * Glue between ARCore frames (GL thread) and the signal readings: drops a coloured orb for each new
 * reading of the tracked signal and projects everything to screen for the Compose overlay.
 */
class ArState(private val latest: (String) -> RssiSample?) {

    private val trail = SignalTrail()
    private val _overlay = MutableStateFlow(ArOverlay())
    val overlay: StateFlow<ArOverlay> = _overlay.asStateFlow()

    private val _targetId = MutableStateFlow<String?>(null)
    val targetId: StateFlow<String?> = _targetId.asStateFlow()

    // GL thread only.
    private var lastSampleMs = Long.MIN_VALUE

    fun setTarget(id: String?) {
        if (id == _targetId.value) return
        _targetId.value = id
        clear()
    }

    /** Also needed when a new AR session starts: its world coordinates don't match the old ones. */
    fun clear() {
        trail.clear()
        lastSampleMs = Long.MIN_VALUE
    }

    fun onFrame(f: ArFrame) {
        val id = _targetId.value
        val sample = id?.let(latest)
        if (!f.tracking) {
            _overlay.value = ArOverlay(tracking = false, hint = f.hint, orbCount = trail.size(), live = sample)
            return
        }
        if (sample != null && sample.timeMs > lastSampleMs) {
            lastSampleMs = sample.timeMs
            // Drawn a little in front of and below the phone, so it's visible right away as you walk.
            val display = f.position + f.forward * ORB_AHEAD_M - f.up * ORB_BELOW_M
            trail.add(f.position, display, sample.rssi, sample.timeMs)
        }
        val w = f.width.toFloat()
        val h = f.height.toFloat()
        val orbs = trail.orbs().mapNotNull { o ->
            val p = ArMath.project(o.position, f.view, f.proj, w, h) ?: return@mapNotNull null
            if (p.depth < MIN_DEPTH_M) return@mapNotNull null
            OrbOnScreen(p.x, p.y, ArMath.screenRadius(ORB_RADIUS_M, p.depth, f.proj, h), Finder.strength(o.rssi.toFloat()), p.depth)
        }.sortedByDescending { it.depth } // far ones first, near ones drawn on top

        val peak = trail.peak()?.let { pk ->
            val distance = pk.position.distanceTo(f.position)
            val on = ArMath.project(pk.position, f.view, f.proj, w, h)
            if (on != null && on.x in 0f..w && on.y in 0f..h) {
                PeakOnScreen(on.x, on.y, true, 0f, pk.rssi, distance)
            } else {
                ArMath.edge(pk.position, f.view, f.proj, w, h, EDGE_INSET_PX)?.let { e ->
                    PeakOnScreen(e.x, e.y, false, e.angleRadians, pk.rssi, distance)
                }
            }
        }
        _overlay.value = ArOverlay(tracking = true, hint = null, orbs = orbs, peak = peak, orbCount = trail.size(), live = sample)
    }

    companion object {
        const val ORB_AHEAD_M = 0.6f
        const val ORB_BELOW_M = 0.15f
        const val ORB_RADIUS_M = 0.06f
        const val MIN_DEPTH_M = 0.15f
        const val EDGE_INSET_PX = 90f
    }
}
