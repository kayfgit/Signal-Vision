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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Warns when an item tracker seems to be travelling with you. Fed by the recorder (it needs your
 * position, so it works while recording); alerts show as a notification and at the top of the Signals
 * list. Trackers you mark as yours are remembered on this phone. Thread-safe.
 */
object TrackerAlerts {
    const val ACTION_LOCATE = "app.signalvision.action.LOCATE"
    const val EXTRA_ID = "id"

    private const val CHANNEL = "tracker-alerts"
    private const val PREFS = "tracker-alerts"
    private const val KEY_IGNORED = "ignored"

    /** Steadier than the log's: a tag in a bag is often heard with the phone in a pocket. */
    private val gate = SampleGate(maxAccuracyM = 50f)

    private val watch = TrackerWatch()
    private var loaded = false

    private val mutable = MutableStateFlow<List<TrackerAlert>>(emptyList())

    /** Trackers following you now. */
    val alerts: StateFlow<List<TrackerAlert>> = mutable.asStateFlow()

    /** Whether [source] is a tracker worth watching. */
    fun watches(source: SignalSource?) = source?.identity?.type == DeviceType.TRACKER

    /** A sighting of [source] while at [fix] ([nowMs] since boot, [wallMs] clock time). */
    fun offer(context: Context, source: SignalSource?, fix: SampleGate.Fix?, nowMs: Long, wallMs: Long) {
        if (source == null || !watches(source) || !gate.fixUsable(fix, nowMs)) return
        fix!!
        val raised = synchronized(this) {
            load(context)
            watch.offer(source.id, source.customName ?: source.identity!!.label, fix.lat, fix.lon, nowMs, wallMs)
                .also { mutable.value = watch.alerts(nowMs) }
        }
        raised?.let { notify(context, it) }
    }

    /** Drops alerts about trackers that have gone. */
    fun refresh(nowMs: Long) = synchronized(this) {
        if (loaded) mutable.value = watch.alerts(nowMs)
    }

    /** "It's mine": never alert about [id] again. */
    fun ignore(context: Context, id: String, nowMs: Long) {
        synchronized(this) {
            load(context)
            watch.ignore(id)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ids = prefs.getStringSet(KEY_IGNORED, emptySet()).orEmpty() + id
            prefs.edit { putStringSet(KEY_IGNORED, ids) }
            mutable.value = watch.alerts(nowMs)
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
    }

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
