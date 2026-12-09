package app.signalvision.log

import app.signalvision.data.Geo

/**
 * Decides which readings are worth logging, so the log stays small and even: only with a recent,
 * accurate GPS fix, at most one reading per signal every [minIntervalMs] while walking, and only one
 * every [stillIntervalMs] while standing still (so waiting at a crossing doesn't pile up readings).
 */
class SampleGate(
    private val minIntervalMs: Long = 2_000,
    private val stillIntervalMs: Long = 15_000,
    private val stillMeters: Double = 3.0,
    private val maxAccuracyM: Float = 25f,
    private val maxFixAgeMs: Long = 10_000
) {
    data class Fix(val lat: Double, val lon: Double, val accuracyM: Float, val timeMs: Long)

    private class Last(val timeMs: Long, val lat: Double, val lon: Double)

    private val last = HashMap<String, Last>()

    /** True if the GPS fix is good enough to log anything at [nowMs]. */
    fun fixUsable(fix: Fix?, nowMs: Long): Boolean = fix != null && fix.accuracyM <= maxAccuracyM && nowMs - fix.timeMs <= maxFixAgeMs

    /** Whether to log a reading of [sourceId] now; remembers it if so. */
    fun accept(sourceId: String, fix: Fix?, nowMs: Long): Boolean {
        if (!fixUsable(fix, nowMs)) return false
        fix!!
        val prev = last[sourceId]
        if (prev != null) {
            val dt = nowMs - prev.timeMs
            if (dt < minIntervalMs) return false
            val moved = Geo.distance(prev.lat, prev.lon, fix.lat, fix.lon)
            if (moved < stillMeters && dt < stillIntervalMs) return false
        }
        last[sourceId] = Last(nowMs, fix.lat, fix.lon)
        return true
    }

    fun reset() = last.clear()
}
