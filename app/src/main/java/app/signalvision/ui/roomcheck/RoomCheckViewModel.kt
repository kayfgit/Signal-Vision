package app.signalvision.ui.roomcheck

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.data.BleScanner
import app.signalvision.data.WifiScanner
import app.signalvision.log.SignalLogDb
import app.signalvision.log.TrackerAlerts
import app.signalvision.roomcheck.Answer
import app.signalvision.roomcheck.RadioSweep
import app.signalvision.roomcheck.Report
import app.signalvision.roomcheck.RoomCheck
import app.signalvision.roomcheck.Step
import app.signalvision.signals.SignalHub
import app.signalvision.signals.SignalNames
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The guided room check: listens for camera-like signals and trackers, then walks you through a lens and a
 * night-vision check with the camera, and puts it all in one report. Kept in memory only.
 */
class RoomCheckViewModel(app: Application) : AndroidViewModel(app) {

    /** Live numbers for the radio step. */
    data class RadioState(val elapsedMs: Long = 0, val heard: Int = 0, val cameraLike: Int = 0, val trackers: Int = 0)

    private val hub = SignalHub.get(app)
    val wifiState: StateFlow<WifiScanner.State> = hub.wifiState
    val bleState: StateFlow<BleScanner.State> = hub.bleState

    private val _step = MutableStateFlow(Step.INTRO)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val _radio = MutableStateFlow(RadioState())
    val radio: StateFlow<RadioState> = _radio.asStateFlow()

    private val _report = MutableStateFlow<Report?>(null)
    val report: StateFlow<Report?> = _report.asStateFlow()

    /** When the report was made, as shown and shared. */
    var reportTime: String = ""
        private set

    private val names: StateFlow<Map<String, String>> = SignalLogDb.get(app).dao().names()
        .map { rows -> rows.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val sweep = RadioSweep()
    private var radioSkipped = false
    private var lens = Answer.SKIPPED
    private var ir = Answer.SKIPPED
    private var tickJob: Job? = null

    /** Opens the check at its first screen. */
    fun open() {
        if (_step.value == Step.RESULT || _step.value == Step.INTRO) reset(Step.INTRO)
    }

    fun start() = reset(Step.RADIO)

    /** Starts over, straight into listening. */
    fun again() = reset(Step.RADIO)

    private fun reset(step: Step) {
        pauseRadio()
        sweep.reset()
        radioSkipped = false
        lens = Answer.SKIPPED
        ir = Answer.SKIPPED
        _radio.value = RadioState()
        _report.value = null
        _step.value = step
    }

    /** While the radio step is on screen. */
    fun resumeRadio() {
        if (tickJob != null || _step.value != Step.RADIO) return
        hub.acquire(USER) { WIFI_INTERVAL_MS }
        hub.scanNow()
        tickJob = viewModelScope.launch {
            var last = SystemClock.elapsedRealtime()
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                listen(now, now - last)
                last = now
                if (_radio.value.elapsedMs >= RadioSweep.DURATION_MS) {
                    finishRadio()
                    break
                }
                delay(TICK_MS)
            }
        }
    }

    fun pauseRadio() {
        tickJob?.cancel()
        tickJob = null
        hub.release(USER)
    }

    private fun listen(now: Long, stepMs: Long) {
        sweep.offer(SignalNames.apply(hub.store.snapshot(now), names.value))
        _radio.value = RadioState(
            elapsedMs = _radio.value.elapsedMs + stepMs,
            heard = sweep.heard,
            cameraLike = sweep.cameraLike,
            trackers = sweep.trackers
        )
    }

    /** Ends listening (time's up, or you tapped Done / Skip) and moves on to the lens check. */
    fun finishRadio(skipped: Boolean = false) {
        if (_step.value != Step.RADIO) return
        pauseRadio()
        radioSkipped = skipped
        _step.value = Step.LENS
    }

    /** Your answer for the lens or night-vision step. */
    fun answer(a: Answer) {
        when (_step.value) {
            Step.LENS -> {
                lens = a
                _step.value = Step.IR
            }

            Step.IR -> {
                ir = a
                finish()
            }

            else -> Unit
        }
    }

    private fun finish() {
        val context = getApplication<Application>()
        val findings = sweep.findings { s -> s.customName != null || TrackerAlerts.isMine(context, s.id) }
        reportTime = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date())
        _report.value = RoomCheck.report(findings, sweep.heard, radioSkipped, lens, ir)
        _step.value = Step.RESULT
    }

    fun shareText(): String? = _report.value?.let { RoomCheck.shareText(it, reportTime) }

    override fun onCleared() = pauseRadio()

    companion object {
        private const val USER = "room-check"
        private const val TICK_MS = 500L

        /** Ask often; Android keeps it to about 4 scans per 2 minutes anyway. */
        private const val WIFI_INTERVAL_MS = 5_000L
    }
}
