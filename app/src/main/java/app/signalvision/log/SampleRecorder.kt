package app.signalvision.log

import app.signalvision.signals.Identity
import app.signalvision.signals.Observation
import app.signalvision.signals.SignalSource

/**
 * Turns live sightings plus the phone's GPS fix into rows for the signal log, buffered until [drain].
 * Skips readings that are too old to match the current position (cached Wi-Fi results) and lets the
 * [gate] thin out the rest. No Android code, so it can be tested on its own. Not thread-safe.
 */
class SampleRecorder(private val gate: SampleGate = SampleGate(), private val maxAgeMs: Long = MAX_AGE_MS) {

    class Batch(val sources: List<LoggedSource>, val samples: List<LoggedSample>) {
        val isEmpty get() = samples.isEmpty()
    }

    private val pendingSources = LinkedHashMap<String, LoggedSource>()
    private val pendingSamples = ArrayList<LoggedSample>()
    private val heard = HashSet<String>()

    /** Readings logged since this recorder was made. */
    var total = 0
        private set

    /** Different signals logged since this recorder was made. */
    val signals get() = heard.size

    /**
     * [o] with its [source] as the live list knows it; [fix] the current GPS fix (times in ms since boot,
     * like [Observation.timeMs]); [nowMs] ms since boot; [wallMs] the clock time for the log.
     */
    fun offer(o: Observation, source: SignalSource?, fix: SampleGate.Fix?, nowMs: Long, wallMs: Long): Boolean {
        if (source == null || nowMs - o.timeMs > maxAgeMs) return false
        if (!gate.accept(source.id, fix, nowMs)) return false
        fix!!
        val heardAt = wallMs - (nowMs - o.timeMs)
        pendingSources[source.id] = LoggedSource(
            id = source.id,
            kind = source.kind.name,
            address = source.address,
            // What it says it is ("AirPods Pro") when it has no name of its own.
            name = source.name ?: source.identity?.takeIf { it.specificity > Identity.MAKER }?.label,
            vendor = source.vendor?.name,
            suspicion = source.assessment.level.ordinal,
            firstSeenMs = pendingSources[source.id]?.firstSeenMs ?: heardAt,
            lastSeenMs = heardAt
        )
        pendingSamples +=
            LoggedSample(sourceId = source.id, time = heardAt, lat = fix.lat, lon = fix.lon, accuracyM = fix.accuracyM, rssi = o.rssi)
        heard += source.id
        total++
        return true
    }

    /** Everything buffered since the last call. */
    fun drain(): Batch {
        val b = Batch(pendingSources.values.toList(), pendingSamples.toList())
        pendingSources.clear()
        pendingSamples.clear()
        return b
    }

    companion object {
        /** A Wi-Fi scan takes a few seconds; older readings may be from somewhere else. */
        const val MAX_AGE_MS = 8_000L
    }
}
