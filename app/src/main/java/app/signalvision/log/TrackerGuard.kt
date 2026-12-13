package app.signalvision.log

import android.Manifest
import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import app.signalvision.data.BleScanner
import app.signalvision.signals.Observation
import app.signalvision.signals.SignalHub
import app.signalvision.signals.TrackerFilters
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tracker Guard: tracker alerts without recording. About every 15 minutes (Android's job scheduler decides,
 * and waits longer when the phone is idle) it listens for item trackers for [SCAN_MS] and takes one location
 * fix, then hands what it heard to [TrackerAlerts], which raises the alert when one tag keeps turning up in
 * different places. Only listens; positions stay on the phone and are forgotten after a few hours.
 */
object TrackerGuard {
    private const val PREFS = "tracker-guard"
    private const val KEY_ON = "on"
    private const val KEY_LAST = "last"
    private const val KEY_HEARD = "heard"
    private const val KEY_PROBLEM = "problem"

    private const val JOB_PERIODIC = 4_201
    private const val JOB_NOW = 4_202

    /** How long each check listens. Find My tags advertise every 2 s, Tile and SmartTag about every second. */
    const val SCAN_MS = 10_000L

    const val PERIOD_MS = 15 * 60_000L

    private val mutable = MutableStateFlow(GuardStatus())
    val status: StateFlow<GuardStatus> = mutable.asStateFlow()

    private var loaded = false

    /** Reads the saved state (once). */
    fun load(context: Context): GuardStatus = synchronized(this) {
        if (!loaded) {
            loaded = true
            val p = prefs(context)
            mutable.value = GuardStatus(
                enabled = p.getBoolean(KEY_ON, false),
                lastCheckWallMs = p.getLong(KEY_LAST, 0L).takeIf { it > 0 },
                trackersHeard = p.getInt(KEY_HEARD, 0),
                problem = p.getString(KEY_PROBLEM, null)?.let { n -> GuardProblem.entries.find { it.name == n } }
            )
        }
        mutable.value
    }

    fun setEnabled(context: Context, on: Boolean) {
        load(context)
        prefs(context).edit { putBoolean(KEY_ON, on) }
        mutable.value = mutable.value.copy(enabled = on, problem = if (on) mutable.value.problem else null)
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (on) {
            js.schedule(
                JobInfo.Builder(JOB_PERIODIC, ComponentName(context, TrackerGuardJob::class.java))
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)
                    .build()
            )
            checkNow(context)
        } else {
            js.cancel(JOB_PERIODIC)
            js.cancel(JOB_NOW)
        }
    }

    /** Runs a check straight away (when it's on). */
    fun checkNow(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        js.schedule(
            JobInfo.Builder(JOB_NOW, ComponentName(context, TrackerGuardJob::class.java))
                .setOverrideDeadline(1_000)
                .build()
        )
    }

    /** What stops a check now, if anything. Notifications are separate: checks still run without them. */
    fun problem(context: Context): GuardProblem? {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val location = context.getSystemService(LocationManager::class.java)
        return when {
            adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) -> GuardProblem.NO_BLUETOOTH

            !granted(Manifest.permission.ACCESS_FINE_LOCATION) -> GuardProblem.NO_LOCATION_PERMISSION

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !granted(
                Manifest.permission.BLUETOOTH_SCAN
            ) -> GuardProblem.NO_BLUETOOTH_PERMISSION

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ->
                GuardProblem.NO_BACKGROUND_LOCATION

            !adapter.isEnabled -> GuardProblem.BLUETOOTH_OFF

            location == null || !LocationManagerCompat.isLocationEnabled(location) -> GuardProblem.LOCATION_OFF

            else -> null
        }
    }

    /** One background check. Main thread. */
    suspend fun check(context: Context) {
        if (!load(context).enabled) return
        problem(context)?.let {
            record(context, trackers = 0, problem = it)
            return
        }
        val (heard, fix) = coroutineScope {
            val fix = async { currentFix(context) }
            scan(context) to fix.await()
        }
        val names = runCatching { SignalLogDb.get(context).dao().names().first().associate { it.id to it.name } }.getOrDefault(emptyMap())
        val store = SignalHub.get(context).store
        val trackers = HashSet<String>()
        val now = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        for (o in heard) {
            store.add(o)
            val id = store.idFor(o) ?: continue
            val source = store.source(id)?.let { s -> names[s.id]?.let { s.copy(customName = it) } ?: s } ?: continue
            if (!TrackerAlerts.watches(source)) continue
            trackers += source.id
            TrackerAlerts.offer(context, source, fix, now, wall, TrackerAlerts.guardGate)
        }
        TrackerAlerts.flush(context)
        record(context, trackers.size, if (fix == null) GuardProblem.NO_FIX else null)
    }

    private fun record(context: Context, trackers: Int, problem: GuardProblem?) {
        val wall = System.currentTimeMillis()
        prefs(context).edit {
            putLong(KEY_LAST, wall)
            putInt(KEY_HEARD, trackers)
            putString(KEY_PROBLEM, problem?.name)
        }
        mutable.value = mutable.value.copy(lastCheckWallMs = wall, trackersHeard = trackers, problem = problem)
    }

    /** Listens for trackers only, for [SCAN_MS]. */
    @SuppressLint("MissingPermission") // checked in problem()
    private suspend fun scan(context: Context): List<Observation> {
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return emptyList()
        val heard = ArrayList<Observation>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                synchronized(heard) { heard += BleScanner.toObservation(result) }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                synchronized(heard) { results.forEach { heard += BleScanner.toObservation(it) } }
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .build()
        try {
            scanner.startScan(filters(), settings, callback)
            delay(SCAN_MS)
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalStateException) {
            return emptyList()
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
        return synchronized(heard) { heard.toList() }
    }

    private fun filters(): List<ScanFilter> = TrackerFilters.specs.flatMap { spec ->
        when (spec) {
            is TrackerFilters.Spec.Maker -> listOf(
                ScanFilter.Builder()
                    .setManufacturerData(spec.companyId, byteArrayOf(spec.prefix.toByte()), byteArrayOf(spec.mask.toByte()))
                    .build()
            )

            is TrackerFilters.Spec.Service -> {
                val uuid = ParcelUuid.fromString(TrackerFilters.uuidString(spec.uuid))
                listOf(
                    ScanFilter.Builder().setServiceUuid(uuid).build(),
                    ScanFilter.Builder().setServiceData(uuid, ByteArray(0)).build()
                )
            }

            is TrackerFilters.Spec.ServiceData -> listOf(
                ScanFilter.Builder()
                    .setServiceData(
                        ParcelUuid.fromString(TrackerFilters.uuidString(spec.uuid)),
                        byteArrayOf(spec.prefix.toByte()),
                        byteArrayOf(spec.mask.toByte())
                    )
                    .build()
            )
        }
    }

    /**
     * One fresh location fix: from the fused provider or Wi-Fi and cell towers first (quick, little battery),
     * then GPS. Falls back to a recent one Android already has.
     */
    @SuppressLint("MissingPermission") // checked in problem()
    private suspend fun currentFix(context: Context): SampleGate.Fix? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        for (p in providers) {
            val l = withTimeoutOrNull(FIX_TIMEOUT_MS) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    try {
                        LocationManagerCompat.getCurrentLocation(lm, p, cancel, ContextCompat.getMainExecutor(context)) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    } catch (_: RuntimeException) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (l != null && l.accuracy <= TrackerAlerts.GUARD_ACCURACY_M) return fix(l)
        }
        val now = SystemClock.elapsedRealtimeNanos()
        return providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { now - it.elapsedRealtimeNanos <= LAST_KNOWN_MAX_AGE_MS * 1_000_000 }
            .minByOrNull { it.accuracy }
            ?.let(::fix)
    }

    private fun fix(l: Location) = SampleGate.Fix(l.latitude, l.longitude, l.accuracy, l.elapsedRealtimeNanos / 1_000_000)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val FIX_TIMEOUT_MS = 20_000L
    private const val LAST_KNOWN_MAX_AGE_MS = 2 * 60_000L
}

/** Runs [TrackerGuard.check] when Android's job scheduler says so. */
class TrackerGuardJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            runCatching { TrackerGuard.check(applicationContext) }
            jobFinished(params, false)
        }
        return true
    }

    /** Android ended it early (e.g. the phone went into a deeper sleep): try again later. */
    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        return true
    }
}
