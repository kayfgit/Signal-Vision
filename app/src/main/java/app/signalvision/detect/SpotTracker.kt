package app.signalvision.detect

import kotlin.math.hypot

/** What the scanner is looking for. */
enum class ScanMode {
    /** Night-vision IR LEDs: steady white/purple spots, torch off. */
    IR,

    /** Lens glint with the torch on all the time: steady, small, very bright reflections. */
    GLINT_STEADY,

    /**
     * Lens glint with the torch blinking. A lens reflects the torch straight back, so its glint is
     * there when the torch is on and gone when it is off. Lamps, LEDs and screens stay lit.
     */
    GLINT_BLINK
}

/** Torch state when a frame was taken (only meaningful in [ScanMode.GLINT_BLINK]). */
enum class TorchPhase { ON, OFF, TRANSITION, NONE }

/** A spot that has been seen consistently enough to show to the user. */
data class Candidate(
    val id: Int,
    val x: Float,
    val y: Float,
    val size: Float,
    /** 0..1 */
    val confidence: Float,
    val color: SpotColor
)

/**
 * Follows spots from frame to frame and decides which ones are real.
 * A single bright frame (a reflection while the phone moves, sensor noise) is not enough: a spot
 * has to stay put across many frames, and in blink mode it has to follow the torch.
 */
class SpotTracker(val mode: ScanMode) {

    private class Track(val id: Int, var x: Float, var y: Float, var size: Float) {
        val history = ArrayDeque<Boolean>()
        var age = 0
        var missed = 0
        var confirmed = false
        val colorVotes = IntArray(SpotColor.entries.size)
        var onFrames = 0
        var onSeen = 0
        var offFrames = 0
        var offSeen = 0

        /** [countMiss]: whether not seeing the spot now counts against it. */
        fun record(seen: Boolean, countMiss: Boolean = true) {
            history.addLast(seen)
            if (history.size > WINDOW) history.removeFirst()
            age++
            if (seen) {
                missed = 0
            } else if (countMiss) {
                missed++
            }
        }

        val hits: Int get() = history.count { it }

        /** Share of recent frames (up to [WINDOW]) in which the spot was seen. */
        val steadiness: Float get() = if (history.isEmpty()) 0f else hits.toFloat() / history.size
        val color: SpotColor get() = SpotColor.entries[colorVotes.indices.maxBy { colorVotes[it] }]
    }

    private val tracks = ArrayList<Track>()
    private var nextId = 1

    /** Feeds one frame's spots; returns the confirmed candidates. */
    fun update(spots: List<Spot>, phase: TorchPhase = TorchPhase.NONE): List<Candidate> {
        // Greedy nearest-neighbour matching, closest pairs first.
        val pairs = ArrayList<Triple<Float, Int, Int>>()
        for ((ti, t) in tracks.withIndex()) {
            for ((si, s) in spots.withIndex()) {
                val d = hypot(t.x - s.x, t.y - s.y)
                if (d <= MATCH_DISTANCE) pairs += Triple(d, ti, si)
            }
        }
        pairs.sortBy { it.first }
        val trackUsed = BooleanArray(tracks.size)
        val spotUsed = BooleanArray(spots.size)
        for ((_, ti, si) in pairs) {
            if (trackUsed[ti] || spotUsed[si]) continue
            trackUsed[ti] = true
            spotUsed[si] = true
            val t = tracks[ti]
            val s = spots[si]
            t.x += (s.x - t.x) * SMOOTHING
            t.y += (s.y - t.y) * SMOOTHING
            t.size += (s.size - t.size) * SMOOTHING
            t.colorVotes[s.color.ordinal]++
        }
        for ((ti, t) in tracks.withIndex()) {
            val seen = trackUsed[ti]
            // In blink mode a glint is expected to vanish while the torch is off or switching.
            t.record(seen, countMiss = mode != ScanMode.GLINT_BLINK || phase == TorchPhase.ON)
            when (phase) {
                TorchPhase.ON -> {
                    t.onFrames++
                    if (seen) t.onSeen++
                }

                TorchPhase.OFF -> {
                    t.offFrames++
                    if (seen) t.offSeen++
                }

                else -> Unit
            }
        }
        // Spots in blink-mode OFF frames never start tracks: a glint can't exist without the torch.
        if (!(mode == ScanMode.GLINT_BLINK && phase == TorchPhase.OFF)) {
            for ((si, s) in spots.withIndex()) {
                if (spotUsed[si] || tracks.size >= MAX_TRACKS) continue
                val t = Track(nextId++, s.x, s.y, s.size)
                t.colorVotes[s.color.ordinal]++
                t.record(true)
                if (phase == TorchPhase.ON) {
                    t.onFrames++
                    t.onSeen++
                }
                tracks += t
            }
        }
        tracks.removeAll { it.missed > MAX_MISSED }

        return tracks.mapNotNull { t ->
            val confidence = confidenceOf(t)
            t.confirmed = if (t.confirmed) confidence >= KEEP_CONFIDENCE else confidence >= CONFIRM_CONFIDENCE
            if (t.confirmed) Candidate(t.id, t.x, t.y, t.size, confidence.coerceIn(0f, 1f), t.color) else null
        }
    }

    fun reset() {
        tracks.clear()
    }

    /** Spots currently being followed, confirmed or not (for the "show raw spots" view). */
    val trackCount: Int get() = tracks.size

    private fun confidenceOf(t: Track): Float = when (mode) {
        ScanMode.IR -> {
            if (t.age < MIN_AGE || t.color == SpotColor.COLORED) {
                0f
            } else {
                t.steadiness * if (t.color == SpotColor.PURPLE) 1f else 0.85f
            }
        }

        ScanMode.GLINT_STEADY -> {
            if (t.age < MIN_AGE) 0f else t.steadiness * if (t.color == SpotColor.COLORED) 0.7f else 1f
        }

        ScanMode.GLINT_BLINK -> {
            if (t.onFrames < MIN_PHASE_FRAMES || t.offFrames < MIN_PHASE_FRAMES) {
                0f
            } else {
                val onRate = t.onSeen.toFloat() / t.onFrames
                val offRate = t.offSeen.toFloat() / t.offFrames
                // Must follow the torch: there with it, gone without it.
                if (onRate < 0.6f || offRate > 0.3f) 0f else onRate - offRate
            }
        }
    }

    companion object {
        const val WINDOW = 15
        const val MIN_AGE = 12
        const val MIN_PHASE_FRAMES = 4
        const val MATCH_DISTANCE = 0.05f
        const val SMOOTHING = 0.5f
        const val MAX_TRACKS = 60
        const val MAX_MISSED = 8
        const val CONFIRM_CONFIDENCE = 0.6f
        const val KEEP_CONFIDENCE = 0.4f
    }
}
