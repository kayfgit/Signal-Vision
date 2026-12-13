package app.signalvision.ui.signals

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.data.BleScanner
import app.signalvision.data.WifiScanner
import app.signalvision.log.SignalLogDb
import app.signalvision.log.SignalNameRow
import app.signalvision.log.TrackerAlerts
import app.signalvision.signals.Finder
import app.signalvision.signals.RssiSample
import app.signalvision.signals.SignalHub
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalNames
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import app.signalvision.signals.TrackerAlert
import app.signalvision.signals.Trend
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

/** Wi-Fi + Bluetooth scanning and the hot/cold finder. Results live in memory; names you give signals are saved. */
class SignalsViewModel(app: Application) : AndroidViewModel(app) {

    enum class Filter(val label: String) { ALL("All"), WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), FLAGGED("Cameras") }

    /** What the finder shows for the selected source. */
    data class FinderState(
        val source: SignalSource,
        val strength: Float,
        val trend: Trend,
        val distanceMeters: Float,
        val history: List<RssiSample>,
        /** Not heard from for a while (or dropped from the list). */
        val lost: Boolean,
        val msSinceSeen: Long
    )

    private val hub = SignalHub.get(app)
    private val store = hub.store
    val wifiState: StateFlow<WifiScanner.State> = hub.wifiState
    val bleState: StateFlow<BleScanner.State> = hub.bleState

    private val _sources = MutableStateFlow<List<SignalSource>>(emptyList())
    val sources: StateFlow<List<SignalSource>> = _sources.asStateFlow()

    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    private val _finder = MutableStateFlow<FinderState?>(null)
    val finder: StateFlow<FinderState?> = _finder.asStateFlow()

    private val _filter = MutableStateFlow(Filter.ALL)
    val filter: StateFlow<Filter> = _filter.asStateFlow()

    private val dao = SignalLogDb.get(app).dao()

    /** Trackers that seem to be travelling with you (watched while recording, and by Tracker Guard). */
    val trackerAlerts: StateFlow<List<TrackerAlert>> = TrackerAlerts.alerts

    /** Names you gave signals, by id. */
    private val names: StateFlow<Map<String, String>> = dao.names()
        .map { rows -> rows.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private var tickJob: Job? = null

    init {
        // Alerts raised by Tracker Guard while the app was closed.
        TrackerAlerts.prepare(app)
        // A rename shows straight away, not at the next tick.
        viewModelScope.launch { names.collect { if (tickJob != null) tick() } }
    }

    fun start() {
        if (tickJob != null) return
        hub.acquire(USER) {
            // The connected network is read every second anyway; others need scans, which Android limits.
            val tracked = _selectedId.value?.let { id -> _sources.value.find { it.id == id } }
            val needsScans = tracked?.kind == SignalKind.WIFI && !tracked.connected
            if (needsScans && hub.wifiState.value != WifiScanner.State.THROTTLED) FINDER_WIFI_INTERVAL_MS else WIFI_INTERVAL_MS
        }
        tickJob = viewModelScope.launch {
            while (isActive) {
                tick()
                delay(TICK_MS)
            }
        }
    }

    fun stop() {
        tickJob?.cancel()
        tickJob = null
        hub.release(USER)
    }

    /** After the user fixed something (permission, Bluetooth, location). */
    fun restart() {
        if (tickJob == null) start() else hub.restart()
    }

    fun select(id: String?) {
        _selectedId.value = id
        _finder.value = null
        if (id?.startsWith(SignalKind.WIFI.name) == true) hub.scanNow()
        tick()
    }

    fun setFilter(filter: Filter) {
        _filter.value = filter
    }

    /** Gives a signal your own name; blank text removes it. Saved on this phone. */
    fun rename(id: String, input: String) {
        val name = SignalNames.normalize(input)
        viewModelScope.launch {
            if (name == null) dao.deleteName(id) else dao.saveName(SignalNameRow(id, name, System.currentTimeMillis()))
        }
    }

    /** "It's mine": stop alerting about this tracker. */
    fun ignoreTracker(id: String) = TrackerAlerts.ignore(getApplication(), id)

    /** The latest reading of one source (thread-safe; used by the AR view on its render thread). */
    fun latest(id: String): RssiSample? = store.latest(id)

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        TrackerAlerts.refresh()
        val list = SignalNames.apply(store.snapshot(now), names.value)
        _sources.value = list
        val id = _selectedId.value ?: return
        val source = list.find { it.id == id }
        if (source == null) {
            // Dropped from the list: keep showing the last reading, marked lost.
            _finder.value =
                _finder.value?.takeIf { it.source.id == id }?.let {
                    it.copy(
                        source = it.source.copy(customName = names.value[id]),
                        lost = true,
                        msSinceSeen = now - it.source.lastSeenMs
                    )
                }
            return
        }
        val history = store.history(id)
        val since = now - source.lastSeenMs
        _finder.value = FinderState(
            source = source,
            strength = Finder.strength(source.smoothedRssi),
            trend = Finder.trend(history, now, source.kind),
            distanceMeters = Finder.distanceMeters(source.smoothedRssi, source.kind, source.txPower),
            history = history,
            lost = since > if (source.kind == SignalKind.WIFI) WIFI_LOST_MS else BLE_LOST_MS,
            msSinceSeen = since
        )
    }

    fun visible(list: List<SignalSource>, filter: Filter): List<SignalSource> = when (filter) {
        Filter.ALL -> list

        Filter.WIFI -> list.filter { it.kind == SignalKind.WIFI }

        Filter.BLUETOOTH -> list.filter { it.kind == SignalKind.BLE }

        Filter.FLAGGED ->
            list.filter { it.assessment.level != Suspicion.NONE }
                .sortedWith(compareByDescending<SignalSource> { it.assessment.level.ordinal }.thenByDescending { it.smoothedRssi })
    }

    override fun onCleared() = stop()

    companion object {
        private const val USER = "signals-screen"
        const val TICK_MS = 500L
        const val WIFI_INTERVAL_MS = 30_000L
        const val FINDER_WIFI_INTERVAL_MS = 5_000L
        const val BLE_LOST_MS = 8_000L
        const val WIFI_LOST_MS = 70_000L
    }
}
