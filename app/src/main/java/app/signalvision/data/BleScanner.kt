package app.signalvision.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.util.size
import app.signalvision.signals.Advert
import app.signalvision.signals.Observation
import app.signalvision.signals.SignalKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Listens for Bluetooth Low Energy advertisements: the short "I'm here" packets devices broadcast.
 * Passive: it never connects to or pairs with anything.
 */
class BleScanner(context: Context, private val onResult: (Observation) -> Unit) {

    enum class State { IDLE, SCANNING, BLUETOOTH_OFF, LOCATION_OFF, NO_PERMISSION, UNSUPPORTED, FAILED }

    private val app = context.applicationContext
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val location: LocationManager? = app.getSystemService(LocationManager::class.java)

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    private var scanning = false

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = onResult(toObservation(result))

        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { onResult(toObservation(it)) }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            _state.value = State.FAILED
        }
    }

    fun hasPermission(): Boolean {
        val location = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return location
        // Without "neverForLocation", Android 12+ wants both Nearby devices and location.
        return location &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission") // checked in hasPermission()
    fun start() {
        if (scanning) return
        val a = adapter
        _state.value = when {
            a == null -> State.UNSUPPORTED

            !hasPermission() -> State.NO_PERMISSION

            !a.isEnabled -> State.BLUETOOTH_OFF

            Build.VERSION.SDK_INT < Build.VERSION_CODES.S && location != null && !LocationManagerCompat.isLocationEnabled(location) ->
                State.LOCATION_OFF

            else -> {
                val scanner = a.bluetoothLeScanner
                if (scanner == null) {
                    State.BLUETOOTH_OFF
                } else {
                    val settings = ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                        .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                        .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                        .setReportDelay(0)
                        .build()
                    try {
                        scanner.startScan(null, settings, callback)
                        scanning = true
                        State.SCANNING
                    } catch (_: SecurityException) {
                        State.NO_PERMISSION
                    } catch (_: IllegalStateException) {
                        State.BLUETOOTH_OFF
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (scanning) {
            runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
            scanning = false
        }
        _state.value = State.IDLE
    }

    companion object {
        /** What a scan result says, as the app keeps it. */
        fun toObservation(r: ScanResult): Observation {
            val record = r.scanRecord
            val makers = record?.manufacturerSpecificData
            val ids = if (makers == null) emptyList() else List(makers.size) { makers.keyAt(it) }
            val public = if (Build.VERSION.SDK_INT >= 35) r.device.addressType == BluetoothDevice.ADDRESS_TYPE_PUBLIC else null
            return Observation(
                kind = SignalKind.BLE,
                address = r.device.address,
                name = record?.deviceName,
                rssi = r.rssi,
                timeMs = r.timestampNanos / 1_000_000, // nanoseconds since boot
                companyIds = ids,
                txPower = record?.txPowerLevel?.takeIf { it != Int.MIN_VALUE && it != 127 },
                addressIsPublic = public,
                advert = Advert.parse(record?.bytes)
            )
        }
    }
}
