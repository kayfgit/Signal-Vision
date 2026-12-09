package app.signalvision.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plain Android LocationManager tracking (no Google Play Services needed).
 * Keeps the best recent fix from the fused / GPS / network providers.
 */
class LocationTracker(context: Context, private val intervalMs: Long = 2_000L, private val minDistanceM: Float = 2f) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val _location = MutableStateFlow<Location?>(null)
    val location: StateFlow<Location?> = _location.asStateFlow()
    private var running = false

    private val listener = LocationListener { offer(it) }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isLocationEnabled(): Boolean = LocationManagerCompat.isLocationEnabled(manager)

    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !hasPermission()) return
        running = true
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { runCatching { manager.allProviders.contains(it) }.getOrDefault(false) }

        providers.forEach { p ->
            runCatching { manager.getLastKnownLocation(p) }.getOrNull()?.let(::offer)
            runCatching { manager.requestLocationUpdates(p, intervalMs, minDistanceM, listener, Looper.getMainLooper()) }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { manager.removeUpdates(listener) }
    }

    private fun offer(new: Location) {
        val current = _location.value
        if (current == null || isBetter(new, current)) _location.value = new
    }

    /** Newer fixes win unless they are much less accurate than a still-recent one. */
    private fun isBetter(new: Location, old: Location): Boolean {
        val dt = new.time - old.time
        if (dt > 30_000) return true
        if (dt < -30_000) return false
        val accDelta = new.accuracy - old.accuracy
        return when {
            accDelta <= 0 -> true
            dt > 0 && accDelta < 50 -> true
            else -> false
        }
    }
}
