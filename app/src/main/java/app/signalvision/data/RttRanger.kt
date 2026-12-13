package app.signalvision.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Wi-Fi round-trip-time ranging (IEEE 802.11mc / 802.11az): the phone times radio pings to an access
 * point and gets its distance to within 1–2 m, through walls, with no calibration. It only works with
 * access points that answer these pings (many recent routers and mesh points do), on phones that
 * support it (most since Android 9). Each answer also carries a fresh signal strength, several times a
 * second, far faster than ordinary Wi-Fi scans allow.
 */
class RttRanger(context: Context) {

    /** Why ranging isn't running, or [RANGING] when it is. */
    enum class Status { RANGING, PHONE_UNSUPPORTED, NOT_A_RESPONDER, NO_PERMISSION, OFF }

    data class Range(val distanceM: Float, val sdM: Float, val rssi: Int, val timeMs: Long)

    private val app = context.applicationContext
    private val wifi = app.getSystemService(WifiManager::class.java)
    private val rtt: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
    ) {
        app.getSystemService(WifiRttManager::class.java)
    } else {
        null
    }
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "wifi-rtt").apply { isDaemon = true } }
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var bssid: String? = null

    @Volatile private var onRange: ((Range) -> Unit)? = null

    @Volatile private var inFlight = false

    /** Current state; read it on any thread. */
    @Volatile var status: Status = Status.OFF
        private set

    val phoneSupports: Boolean get() = rtt != null

    /** Ranges [address] (a BSSID) a few times a second until [stop], calling [onRange] on a background thread. */
    fun start(address: String, onRange: (Range) -> Unit) {
        stop()
        if (rtt == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            status = Status.PHONE_UNSUPPORTED
            return
        }
        bssid = address.lowercase()
        this.onRange = onRange
        status = Status.RANGING
        handler.post(tick)
    }

    fun stop() {
        handler.removeCallbacks(tick)
        bssid = null
        onRange = null
        if (status == Status.RANGING) status = Status.OFF
    }

    fun close() {
        stop()
        executor.shutdownNow()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (bssid == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            if (!inFlight) rangeOnce()
            if (status == Status.RANGING) handler.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission") // checked just below
    private fun rangeOnce() {
        val manager = rtt as? WifiRttManager ?: return
        val target = bssid ?: return
        val nearbyOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(Manifest.permission.NEARBY_WIFI_DEVICES)
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION) || !nearbyOk) {
            status = Status.NO_PERMISSION
            return
        }
        if (!manager.isAvailable) return // Wi-Fi or location off for now; try again next tick
        val ap = runCatching { wifi?.scanResults }.getOrNull()?.firstOrNull { it.BSSID.equals(target, ignoreCase = true) } ?: return
        if (!isResponder(ap)) {
            status = Status.NOT_A_RESPONDER
            return
        }
        val request = RangingRequest.Builder().addAccessPoint(ap).build()
        inFlight = true
        try {
            manager.startRanging(
                request,
                executor,
                object : RangingResultCallback() {
                    override fun onRangingFailure(code: Int) {
                        inFlight = false
                    }

                    override fun onRangingResults(results: List<RangingResult>) {
                        inFlight = false
                        val r = results.firstOrNull { it.status == RangingResult.STATUS_SUCCESS } ?: return
                        onRange?.invoke(
                            Range(r.distanceMm / 1000f, r.distanceStdDevMm / 1000f, r.rssi, r.rangingTimestampMillis)
                        )
                    }
                }
            )
        } catch (_: SecurityException) {
            inFlight = false
            status = Status.NO_PERMISSION
        } catch (_: IllegalArgumentException) {
            inFlight = false
            status = Status.NOT_A_RESPONDER
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun isResponder(ap: ScanResult): Boolean = ap.is80211mcResponder ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && ap.is80211azNtbResponder)

    companion object {
        const val INTERVAL_MS = 300L
    }
}
