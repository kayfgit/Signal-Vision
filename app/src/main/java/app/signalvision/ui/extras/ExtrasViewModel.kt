package app.signalvision.ui.extras

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.data.LocationTracker
import app.signalvision.extras.MagnetMonitor
import app.signalvision.extras.MagnetReading
import app.signalvision.extras.MagnetTracker
import app.signalvision.extras.SdrClient
import app.signalvision.extras.SdrMode
import app.signalvision.extras.UltrasoundFrame
import app.signalvision.extras.UltrasoundMonitor
import app.signalvision.extras.UltrasoundTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

enum class ExtraTool(val label: String) { ULTRASOUND("Ultrasound"), MAGNET("Magnet"), UWB("UWB"), SDR("Radio") }

/** The Extras tab: microphone ultrasound, magnetometer, UWB status and the RTL-SDR receiver. */
class ExtrasViewModel(app: Application) : AndroidViewModel(app) {

    private val _tool = MutableStateFlow(ExtraTool.ULTRASOUND)
    val tool: StateFlow<ExtraTool> = _tool.asStateFlow()

    // ---- ultrasound ----
    private val _ultrasound = MutableStateFlow<UltrasoundFrame?>(null)
    val ultrasound: StateFlow<UltrasoundFrame?> = _ultrasound.asStateFlow()

    /** Rows of the band spectrum, newest first, for the waterfall. */
    private val _usHistory = MutableStateFlow<List<FloatArray>>(emptyList())
    val usHistory: StateFlow<List<FloatArray>> = _usHistory.asStateFlow()

    /** Every tone confirmed since listening started (the list keeps ones that stopped). */
    private val _usSeen = MutableStateFlow<List<UltrasoundTone>>(emptyList())
    val usSeen: StateFlow<List<UltrasoundTone>> = _usSeen.asStateFlow()

    private val _usError = MutableStateFlow<String?>(null)
    val usError: StateFlow<String?> = _usError.asStateFlow()

    private var usJob: Job? = null

    // ---- magnetometer ----
    private val magnetTracker = MagnetTracker()
    private val _magnet = MutableStateFlow<MagnetReading?>(null)
    val magnet: StateFlow<MagnetReading?> = _magnet.asStateFlow()
    private val _magnetHistory = MutableStateFlow<List<Float>>(emptyList())
    val magnetHistory: StateFlow<List<Float>> = _magnetHistory.asStateFlow()
    private var magnetJob: Job? = null

    // ---- SDR ----
    val sdr = SdrClient()
    private val location = LocationTracker(app, intervalMs = 10_000L, minDistanceM = 50f)
    private var locationJob: Job? = null

    private var visible = false

    fun select(tool: ExtraTool) {
        _tool.value = tool
        applyRunning()
    }

    /** The tab is on screen (resumed) or not: sensors only run while it is. */
    fun setVisible(on: Boolean) {
        visible = on
        applyRunning()
    }

    /** Called after the microphone permission was granted. */
    fun retryUltrasound() {
        _usError.value = null
        usJob?.cancel()
        usJob = null
        applyRunning()
    }

    private fun applyRunning() {
        val tool = _tool.value
        if (visible && tool == ExtraTool.ULTRASOUND) startUltrasound() else stopUltrasound()
        if (visible && tool == ExtraTool.MAGNET) startMagnet() else stopMagnet()
    }

    private fun startUltrasound() {
        val app = getApplication<Application>()
        if (usJob != null || !UltrasoundMonitor.hasPermission(app) || _usError.value != null) return
        usJob = viewModelScope.launch {
            UltrasoundMonitor.frames(app)
                .catch { e -> if (e !is CancellationException) _usError.value = e.message ?: "The microphone stopped." }
                .collect { f ->
                    _ultrasound.value = f
                    _usHistory.value = (listOf(f.bandDb) + _usHistory.value).take(HISTORY_ROWS)
                    if (f.tones.isNotEmpty()) {
                        val seen = _usSeen.value.toMutableList()
                        for (t in f.tones) {
                            val i = seen.indexOfFirst { kotlin.math.abs(it.frequencyHz - t.frequencyHz) < SAME_TONE_HZ }
                            if (i >= 0) seen[i] = t.copy(firstSeenMs = seen[i].firstSeenMs) else seen += t
                        }
                        _usSeen.value = seen.sortedByDescending { it.lastSeenMs }
                    }
                }
        }
    }

    private fun stopUltrasound() {
        usJob?.cancel()
        usJob = null
    }

    fun clearUltrasound() {
        _usSeen.value = emptyList()
        _usHistory.value = emptyList()
    }

    private fun startMagnet() {
        if (magnetJob != null) return
        magnetJob = viewModelScope.launch {
            MagnetMonitor.readings(getApplication(), magnetTracker).collect { r ->
                _magnet.value = r
                _magnetHistory.value = (_magnetHistory.value + r.microTesla).takeLast(MAGNET_POINTS)
            }
        }
    }

    private fun stopMagnet() {
        magnetJob?.cancel()
        magnetJob = null
    }

    fun resetMagnet() {
        magnetTracker.resetBaseline()
        _magnetHistory.value = emptyList()
    }

    fun connectSdr(host: String, port: Int, mode: SdrMode, frequencyHz: Long) {
        sdr.connect(host, port, mode, frequencyHz)
        if (mode == SdrMode.ADSB && location.hasPermission()) {
            // The phone's rough position lets single aircraft position messages be decoded.
            location.start()
            locationJob?.cancel()
            locationJob = viewModelScope.launch {
                location.location.collect { l ->
                    sdr.refLat = l?.latitude
                    sdr.refLon = l?.longitude
                }
            }
        }
    }

    fun disconnectSdr() {
        sdr.disconnect()
        locationJob?.cancel()
        locationJob = null
        location.stop()
    }

    override fun onCleared() {
        disconnectSdr()
    }

    private companion object {
        const val HISTORY_ROWS = 120
        const val MAGNET_POINTS = 300
        const val SAME_TONE_HZ = 40f
    }
}
