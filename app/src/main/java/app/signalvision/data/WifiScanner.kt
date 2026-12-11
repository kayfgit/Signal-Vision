package app.signalvision.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.signalvision.signals.Observation
import app.signalvision.signals.SignalKind
import app.signalvision.signals.WifiElement
import app.signalvision.signals.WifiRaw
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lists the Wi-Fi networks (access points) around the phone. Android allows apps about 4 scans every
 * 2 minutes, so this scans at most every [intervalMs] and also uses results other apps triggered.
 * It only reads what networks broadcast; it never joins anything.
 */
class WifiScanner(
    context: Context,
    private val onResults: (List<Observation>) -> Unit,
    /** BSSID of the network the phone is connected to, or null. */
    private val onConnected: (String?) -> Unit = {}
) {

    enum class State { IDLE, SCANNING, THROTTLED, WIFI_OFF, LOCATION_OFF, NO_PERMISSION, UNSUPPORTED }

    private val app = context.applicationContext
    private val wifi: WifiManager? = app.getSystemService(WifiManager::class.java)
    private val location: LocationManager? = app.getSystemService(LocationManager::class.java)

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    /** When the last scan request was accepted (ms since boot), or 0. */
    private val _lastScanAt = MutableStateFlow(0L)
    val lastScanAt: StateFlow<Long> = _lastScanAt.asStateFlow()

    private var job: Job? = null
    private var linkJob: Job? = null
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = deliver()
    }

    fun start(scope: CoroutineScope, intervalMs: () -> Long) {
        stop()
        if (wifi == null) {
            _state.value = State.UNSUPPORTED
            return
        }
        ContextCompat.registerReceiver(
            app,
            receiver,
            IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        registered = true
        job = scope.launch {
            deliver() // cached results from earlier scans are free
            while (isActive) {
                requestScan()
                delay(intervalMs())
            }
        }
        // The connected network's signal can be read any time, without the scan limit.
        linkJob = scope.launch {
            while (isActive) {
                pollLink()
                delay(LINK_POLL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        linkJob?.cancel()
        linkJob = null
        if (registered) {
            runCatching { app.unregisterReceiver(receiver) }
            registered = false
        }
        _state.value = State.IDLE
    }

    /** Asks for a fresh scan now (e.g. when the finder starts). */
    fun scanNow() = requestScan()

    private fun hasPermission() =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun requestScan() {
        val w = wifi ?: return
        _state.value = when {
            !hasPermission() -> State.NO_PERMISSION

            location != null && !LocationManagerCompat.isLocationEnabled(location) -> State.LOCATION_OFF

            !w.isWifiEnabled && !w.isScanAlwaysAvailable -> State.WIFI_OFF

            // startScan is deprecated with no replacement for apps; it returns false when throttled.
            w.startScan() -> State.SCANNING.also { _lastScanAt.value = android.os.SystemClock.elapsedRealtime() }

            else -> State.THROTTLED
        }
    }

    @SuppressLint("MissingPermission") // checked in hasPermission()
    private fun deliver() {
        val w = wifi ?: return
        if (!hasPermission()) return
        val results = runCatching { w.scanResults }.getOrNull() ?: return
        onResults(results.map(::toObservation))
    }

    // getConnectionInfo is deprecated in favour of a network callback, but still returns the signal
    // (and, with location permission, the BSSID) and is far simpler for polling.
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun pollLink() {
        val w = wifi ?: return
        val info = if (hasPermission()) runCatching { w.connectionInfo }.getOrNull() else null
        val bssid = info?.bssid?.takeIf { it != "02:00:00:00:00:00" && info.rssi > -127 }
        onConnected(bssid)
        if (info == null || bssid == null) return
        val ssid = info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        onResults(
            listOf(
                Observation(
                    kind = SignalKind.WIFI,
                    address = bssid,
                    name = ssid,
                    rssi = info.rssi,
                    timeMs = android.os.SystemClock.elapsedRealtime(),
                    frequencyMhz = info.frequency
                )
            )
        )
    }

    @Suppress("DEPRECATION") // ScanResult.SSID: the replacement (wifiSsid) needs API 33
    private fun toObservation(r: ScanResult) = Observation(
        kind = SignalKind.WIFI,
        address = r.BSSID.orEmpty(),
        name = r.SSID?.takeIf { it.isNotBlank() && it != "<unknown ssid>" && it.any { c -> c != '\u0000' } },
        rssi = r.level,
        timeMs = r.timestamp / 1000, // microseconds since boot
        frequencyMhz = r.frequency,
        wifi = details(r)
    )

    @SuppressLint("InlinedApi") // the newer width and standard constants are plain numbers, fine on older Android
    private fun details(r: ScanResult): WifiRaw {
        val width = when (r.channelWidth) {
            ScanResult.CHANNEL_WIDTH_20MHZ -> 20
            ScanResult.CHANNEL_WIDTH_40MHZ -> 40
            ScanResult.CHANNEL_WIDTH_80MHZ -> 80
            ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            ScanResult.CHANNEL_WIDTH_320MHZ -> 320
            else -> null
        }
        var generation: Int? = null
        var elements: List<WifiElement> = emptyList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            generation = when (r.wifiStandard) {
                ScanResult.WIFI_STANDARD_11N -> 4
                ScanResult.WIFI_STANDARD_11AC -> 5
                ScanResult.WIFI_STANDARD_11AX -> 6
                ScanResult.WIFI_STANDARD_11BE -> 7
                else -> null
            }
            elements = runCatching {
                r.informationElements.map { e ->
                    val buf = e.bytes.duplicate()
                    WifiElement(e.id, e.idExt, ByteArray(buf.remaining()).also { buf.get(it) })
                }
            }.getOrDefault(emptyList())
        }
        return WifiRaw(
            capabilities = r.capabilities,
            widthMhz = width,
            wifiGeneration = generation,
            rttResponder = r.is80211mcResponder,
            passpoint = r.isPasspointNetwork,
            elements = elements
        )
    }

    companion object {
        const val LINK_POLL_MS = 1_000L
    }
}
