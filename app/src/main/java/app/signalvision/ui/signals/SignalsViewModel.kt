package app.signalvision.ui.signals

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.data.BleScanner
import app.signalvision.data.WifiScanner
import app.signalvision.signals.Finder
import app.signalvision.signals.RssiSample
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.SignalStore
import app.signalvision.signals.Suspicion
import app.signalvision.signals.Trend
import app.signalvision.signals.VendorDb
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Wi-Fi + Bluetooth scanning and the hot/cold finder. Results live in memory only. */
class SignalsViewModel(app: Application) : AndroidViewModel(app) {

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

    private val vendors = runCatching {
        app.assets.open("vendors.tsv").bufferedReader().use { VendorDb.parse(it.readText()) }
    }.getOrDefault(VendorDb.EMPTY)
    private val store = SignalStore(vendors)

    private val wifi = WifiScanner(app) { store.addAll(it) }
    private val ble = BleScanner(app) { store.add(it) }
    val wifiState: StateFlow<WifiScanner.State> = wifi.state
    val bleState: StateFlow<BleScanner.State> = ble.state

    private val _sources = MutableStateFlow<List<SignalSource>>(emptyList())
    val sources: StateFlow<List<SignalSource>> = _sources.asStateFlow()

    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    private val _finder = MutableStateFlow<FinderState?>(null)
    val finder: StateFlow<FinderState?> = _finder.asStateFlow()

    private val _showAll = MutableStateFlow(false)
    val showAll: StateFlow<Boolean> = _showAll.asStateFlow()

    private var tickJob: Job? = null

    fun start() {
        if (tickJob != null) return
        wifi.start(viewModelScope) {
            val trackingWifi = _selectedId.value?.startsWith(SignalKind.WIFI.name) == true
            if (trackingWifi && wifi.state.value != WifiScanner.State.THROTTLED) FINDER_WIFI_INTERVAL_MS else WIFI_INTERVAL_MS
        }
        ble.start()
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
        wifi.stop()
        ble.stop()
    }

    /** After the user fixed something (permission, Bluetooth, location). */
    fun restart() {
        stop()
        start()
    }

    fun select(id: String?) {
        _selectedId.value = id
        _finder.value = null
        if (id?.startsWith(SignalKind.WIFI.name) == true) wifi.scanNow()
        tick()
    }

    fun setShowAll(all: Boolean) {
        _showAll.value = all
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val list = store.snapshot(now)
        _sources.value = list
        val id = _selectedId.value ?: return
        val source = list.find { it.id == id }
        if (source == null) {
            // Dropped from the list: keep showing the last reading, marked lost.
            _finder.value =
                _finder.value?.takeIf { it.source.id == id }?.let { it.copy(lost = true, msSinceSeen = now - it.source.lastSeenMs) }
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

    fun visible(list: List<SignalSource>, all: Boolean) = if (all) list else list.filter { it.assessment.level != Suspicion.NONE }

    override fun onCleared() = stop()

    companion object {
        const val TICK_MS = 500L
        const val WIFI_INTERVAL_MS = 30_000L
        const val FINDER_WIFI_INTERVAL_MS = 5_000L
        const val BLE_LOST_MS = 8_000L
        const val WIFI_LOST_MS = 70_000L
    }
}
