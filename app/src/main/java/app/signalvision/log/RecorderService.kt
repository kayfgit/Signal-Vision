package app.signalvision.log

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.signalvision.MainActivity
import app.signalvision.R
import app.signalvision.data.LocationTracker
import app.signalvision.data.WifiScanner
import app.signalvision.signals.Observation
import app.signalvision.signals.SignalHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Whether the signal log is recording, for the UI. */
object Recording {
    data class State(
        val active: Boolean = false,
        val startedAtMs: Long = 0L,
        val samples: Int = 0,
        val signals: Int = 0,
        /** A recent, accurate GPS fix is available (otherwise nothing is logged). */
        val gpsReady: Boolean = false
    )

    internal val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()

    fun start(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, RecorderService::class.java).setAction(RecorderService.ACTION_START))
    }

    fun stop(context: Context) {
        context.startService(Intent(context, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
    }
}

/**
 * Logs signals with GPS positions while you walk, also with the screen off, as a foreground service
 * with a notification (Android requires one so you always know it's running). Everything is written to
 * the on-phone database only.
 */
class RecorderService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var hub: SignalHub
    private lateinit var location: LocationTracker
    private lateinit var dao: SignalLogDao
    private val recorder = SampleRecorder()
    private var running = false

    private val listener: (Observation) -> Unit = { o ->
        val src = hub.store.idFor(o)?.let(hub.store::source)
        val now = SystemClock.elapsedRealtime()
        val fix = fix(location.location.value)
        val wall = System.currentTimeMillis()
        synchronized(recorder) { recorder.offer(o, src, fix, now, wall) }
        if (TrackerAlerts.watches(src) && now - o.timeMs <= SampleRecorder.MAX_AGE_MS) TrackerAlerts.offer(this, src, fix, now, wall)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        hub = SignalHub.get(this)
        location = LocationTracker(this, intervalMs = 1_000L, minDistanceM = 0f)
        dao = SignalLogDb.get(this).dao()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            else -> if (!running) begin()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (!location.hasPermission()) {
            stopSelf()
            return
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(0, 0, gpsReady = false),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            )
        } catch (_: Exception) {
            // Android refused (e.g. started from the background): nothing to record.
            stopSelf()
            return
        }
        running = true
        val started = System.currentTimeMillis()
        Recording.mutable.value = Recording.State(active = true, startedAtMs = started)
        location.start()
        hub.addListener(listener)
        hub.acquire(USER) {
            // Scan Wi-Fi as often as Android allows while recording.
            if (hub.wifiState.value == WifiScanner.State.THROTTLED) SignalHub.DEFAULT_WIFI_INTERVAL_MS else RECORDING_WIFI_INTERVAL_MS
        }
        scope.launch {
            while (isActive) {
                delay(FLUSH_MS)
                flush()
                TrackerAlerts.refresh()
                val gps = SampleGate().fixUsable(fix(location.location.value), SystemClock.elapsedRealtime())
                val (total, signals) = synchronized(recorder) { recorder.total to recorder.signals }
                Recording.mutable.value = Recording.State(true, started, total, signals, gps)
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(total, signals, gps))
            }
        }
    }

    private suspend fun flush() {
        val batch = synchronized(recorder) { recorder.drain() }
        if (batch.isEmpty) return
        withContext(Dispatchers.IO) { runCatching { dao.write(batch.sources, batch.samples) } }
    }

    override fun onDestroy() {
        if (running) {
            hub.removeListener(listener)
            hub.release(USER)
            location.stop()
            // Write what's left before going.
            runBlocking { flush() }
            TrackerAlerts.flush(this)
        }
        running = false
        scope.cancel()
        Recording.mutable.value = Recording.State()
        super.onDestroy()
    }

    private fun fix(l: Location?): SampleGate.Fix? = l?.let {
        SampleGate.Fix(
            it.latitude,
            it.longitude,
            if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE,
            it.elapsedRealtimeNanos / 1_000_000
        )
    }

    private fun notification(samples: Int, signals: Int, gpsReady: Boolean): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL) == null) {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Signal recording", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while Signal Vision is logging signals with your location"
                }
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = if (gpsReady) {
            "%,d readings from %,d signals · saved on this phone only".format(
                samples,
                signals
            )
        } else {
            "Waiting for an accurate GPS fix…"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_recording)
            .setContentTitle("Recording signals")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    companion object {
        const val ACTION_START = "app.signalvision.action.START_RECORDING"
        const val ACTION_STOP = "app.signalvision.action.STOP_RECORDING"
        private const val USER = "recorder"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 42
        private const val FLUSH_MS = 5_000L
        private const val RECORDING_WIFI_INTERVAL_MS = 10_000L
    }
}
