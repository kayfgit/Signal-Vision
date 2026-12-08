package app.signalvision.signals

import kotlin.math.pow

enum class Trend { WARMER, COLDER, STEADY, UNKNOWN }

/**
 * The "hot/cold" maths: how strong a signal is, whether it's getting stronger as you walk, and a
 * very rough distance. Radio strength jumps around a lot (bodies, walls, reflections), so trends use
 * averages over a few seconds and distances are only ballpark figures.
 */
object Finder {
    const val WEAKEST_DBM = -100f
    const val STRONGEST_DBM = -35f

    /** Change in average signal, in dB, that counts as warmer or colder. */
    const val TREND_DB = 3f

    /** 0 (barely there) to 1 (right next to it). */
    fun strength(rssi: Float): Float = ((rssi - WEAKEST_DBM) / (STRONGEST_DBM - WEAKEST_DBM)).coerceIn(0f, 1f)

    /**
     * Compares the average of the last [recentMs] with the [previousMs] before it.
     * Bluetooth reports many times a second; Wi-Fi only every few seconds at best, so it uses longer windows.
     */
    fun trend(samples: List<RssiSample>, nowMs: Long, kind: SignalKind): Trend {
        val (recentMs, previousMs) = if (kind == SignalKind.WIFI) 12_000L to 30_000L else 3_000L to 5_000L
        val minSamples = if (kind == SignalKind.WIFI) 1 else 3
        val recent = samples.filter { it.timeMs > nowMs - recentMs }
        val previous = samples.filter { it.timeMs <= nowMs - recentMs && it.timeMs > nowMs - recentMs - previousMs }
        if (recent.size < minSamples || previous.size < minSamples) return Trend.UNKNOWN
        val diff = recent.map { it.rssi }.average() - previous.map { it.rssi }.average()
        return when {
            diff >= TREND_DB -> Trend.WARMER
            diff <= -TREND_DB -> Trend.COLDER
            else -> Trend.STEADY
        }
    }

    /**
     * Ballpark distance in metres from the log-distance path-loss model.
     * Bluetooth: the advertised transmit power, when present, minus ~41 dB gives the strength at 1 m;
     * otherwise a typical -59 dBm. Wi-Fi access points: ~-30 dBm at 1 m.
     */
    fun distanceMeters(rssi: Float, kind: SignalKind, txPower: Int? = null): Float {
        val atOneMeter = when {
            kind == SignalKind.WIFI -> -30f
            txPower != null -> txPower - 41f
            else -> -59f
        }
        val pathLossExponent = if (kind == SignalKind.WIFI) 3f else 2.5f
        return 10f.pow((atOneMeter - rssi) / (10f * pathLossExponent)).coerceIn(0.1f, 500f)
    }
}
