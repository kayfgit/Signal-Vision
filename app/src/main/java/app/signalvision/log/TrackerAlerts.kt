package app.signalvision.log

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import app.signalvision.MainActivity
import app.signalvision.R
import app.signalvision.signals.DeviceType
import app.signalvision.signals.SignalSource
import app.signalvision.signals.TrackerAlert
import app.signalvision.signals.TrackerWatch
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * Warns when an item tracker seems to be travelling with you. Fed by the recorder and by Tracker Guard's
 * background checks (both know your position); alerts show as a notification and at the top of the Signals
 * list. Trackers you mark as yours are remembered on this phone.
 *
 * What it has heard is kept in a file on the phone (ids, labels, rough places, times; forgotten after
 * [TrackerWatch.FORGET_MS]), so Tracker Guard's checks, minutes apart and often in a fresh process, add up.
 * The watch runs on clock time for that reason: it survives restarts. Thread-safe.
 */
object TrackerAlerts {
    const val ACTION_LOCATE = "app.signalvision.action.LOCATE"
    const val EXTRA_ID = "id"

    private const val CHANNEL = "tracker-alerts"
    private const val PREFS = "tracker-alerts"
    private const val KEY_IGNORED = "ignored"
    private const val FILE = "tracker-watch.json"

    /** Steadier than the log's: a tag in a bag is often heard with the phone in a pocket. */
    private val gate = SampleGate(maxAccuracyM = 50f)

    /**
     * For Tracker Guard: one fix every 15 minutes or so, often from Wi-Fi and cell towers. Places are
     * 250 m apart, so 100 m is close enough, and the fix is taken during the check.
     */
    val guardGate = SampleGate(maxAccuracyM = GUARD_ACCURACY_M, maxFixAgeMs = 3 * 60_000L)

    const val GUARD_ACCURACY_M = 100f

    private val json = Json { ignoreUnknownKeys = true }

    /** When the watch was last written to its file (clock time). */
    private var savedAtWallMs = 0L

    private val watch = TrackerWatch()
    private var loaded = false

    private val mutable = MutableStateFlow<List<TrackerAlert>>(emptyList())

    /** Trackers following you now. */
    val alerts: StateFlow<List<TrackerAlert>> = mutable.asStateFlow()

    /** Whether [source] is a tracker worth watching. */
    fun watches(source: SignalSource?) = source?.identity?.type == DeviceType.TRACKER

    /**
     * A sighting of [source] while at [fix] ([nowMs] since boot, to check the fix's age; [wallMs] clock time).
     * [gate] decides whether the fix is good enough.
     */
    fun offer(context: Context, source: SignalSource?, fix: SampleGate.Fix?, nowMs: Long, wallMs: Long, gate: SampleGate = this.gate) {
        if (source == null || !watches(source) || !gate.fixUsable(fix, nowMs)) return
        fix!!
        val raised = synchronized(this) {
            load(context)
            watch.offer(source.id, source.customName ?: source.identity!!.label, fix.lat, fix.lon, wallMs, wallMs)
                .also {
                    mutable.value = watch.alerts(wallMs)
                    if (it != null || wallMs - savedAtWallMs >= SAVE_EVERY_MS) save(context, wallMs)
                }
        }
        raised?.let { notify(context, it) }
    }

    /** Writes what it has heard to the phone now (the end of a background check, or of a recording). */
    fun flush(context: Context) = synchronized(this) {
        if (loaded) save(context, System.currentTimeMillis())
    }

    /** Drops alerts about trackers that have gone. */
    fun refresh() = synchronized(this) {
        if (loaded) mutable.value = watch.alerts(System.currentTimeMillis())
    }

    /** Reads what was heard before, so alerts show as soon as the app opens. */
    fun prepare(context: Context) = synchronized(this) {
        load(context)
        mutable.value = watch.alerts(System.currentTimeMillis())
    }

    /** "It's mine": never alert about [id] again. */
    fun ignore(context: Context, id: String) {
        synchronized(this) {
            load(context)
            watch.ignore(id)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ids = prefs.getStringSet(KEY_IGNORED, emptySet()).orEmpty() + id
            prefs.edit { putStringSet(KEY_IGNORED, ids) }
            mutable.value = watch.alerts(System.currentTimeMillis())
        }
        context.getSystemService(NotificationManager::class.java)?.cancel(notificationId(id))
    }

    /** Whether you said [id] is yours ("It's mine"). */
    fun isMine(context: Context, id: String): Boolean =
        id in context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_IGNORED, emptySet()).orEmpty()

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        val ids = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_IGNORED, emptySet()).orEmpty()
        watch.ignoreAll(ids)
        runCatching {
            val f = File(context.filesDir, FILE)
            if (f.exists()) watch.restore(json.decodeFromString<TrackerWatch.Saved>(f.readText()), System.currentTimeMillis())
        }
    }

    private fun save(context: Context, wallMs: Long) {
        savedAtWallMs = wallMs
        runCatching {
            val f = File(context.filesDir, FILE)
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(json.encodeToString(watch.save(wallMs)))
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    /** During a recording, write at most this often (and whenever an alert is raised). */
    private const val SAVE_EVERY_MS = 60_000L

    private fun notificationId(id: String) = 1_000 + (id.hashCode() and 0x7FFF)

    private fun notify(context: Context, alert: TrackerAlert) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Tracker alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "When an item tracker, like an AirTag, seems to be travelling with you"
                }
            )
        }
        val open = PendingIntent.getActivity(
            context,
            notificationId(alert.id),
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_LOCATE)
                .putExtra(EXTRA_ID, alert.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = "${alert.label} heard near you ${alert.summary}. Tap to find it."
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_tracker)
            .setContentTitle("A tracker may be following you")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        // Without the notification permission this does nothing; the alert still shows in the app.
        runCatching { nm.notify(notificationId(alert.id), notification) }
    }
}
