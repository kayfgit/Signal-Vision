package app.signalvision.extras

import kotlin.math.abs

/** A steady near-ultrasonic tone, like the beacons some ads, apps and shops use to track phones. */
data class UltrasoundTone(
    val frequencyHz: Float,
    /** How far above the background the tone is, in dB. */
    val snrDb: Float,
    val firstSeenMs: Long,
    val lastSeenMs: Long
)

/** One analysed audio block. [bandDb] covers [lowHz]..[highHz] for drawing. */
class UltrasoundFrame(val lowHz: Float, val highHz: Float, val bandDb: FloatArray, val floorDb: Float, val tones: List<UltrasoundTone>)

/**
 * Looks for near-ultrasonic tones (by default 17.5–22 kHz) in microphone audio. Each block of
 * [fftSize] samples is turned into a spectrum; narrow peaks well above the band's background are
 * followed from block to block, and only tones that keep coming back are reported, so clicks and
 * jingling keys don't count. Audio is analysed in memory and never stored.
 */
class UltrasoundDetector(private val sampleRate: Int, private val fftSize: Int = 4096, lowHz: Float = 17_500f, highHz: Float = 22_000f) {
    private val binHz = sampleRate.toFloat() / fftSize
    private val lowBin = (lowHz / binHz).toInt().coerceIn(1, fftSize / 2 - 2)
    private val highBin = (minOf(highHz, sampleRate / 2f - 200f) / binHz).toInt().coerceIn(lowBin + 1, fftSize / 2 - 1)
    private val window = Fft.hann(fftSize)
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)

    private class Track(var bin: Float, val firstMs: Long) {
        var lastMs = firstMs
        var hits = 1
        var misses = 0
        var snr = 0f

        /** Heard (1) or not (0) in each of the last [WINDOW] blocks, newest in bit 0. */
        var recent = 1
        var age = 1

        fun push(heard: Boolean) {
            recent = ((recent shl 1) or (if (heard) 1 else 0)) and WINDOW_MASK
            age++
        }

        val recentRate: Float get() = Integer.bitCount(recent).toFloat() / minOf(age, WINDOW)
    }

    private val tracks = mutableListOf<Track>()

    init {
        require(Fft.isPowerOfTwo(fftSize))
    }

    fun reset() = tracks.clear()

    /** Analyses one block of [fftSize] samples (-1..1). */
    fun process(samples: FloatArray, timeMs: Long): UltrasoundFrame {
        require(samples.size == fftSize)
        for (i in 0 until fftSize) {
            re[i] = samples[i] * window[i]
            im[i] = 0f
        }
        Fft.transform(re, im)
        val band = FloatArray(highBin - lowBin + 1) { k ->
            val b = lowBin + k
            Fft.db(re[b] * re[b] + im[b] * im[b])
        }
        val floor = band.sortedArray()[band.size / 2]

        // Narrow peaks well above the background.
        val peaks = ArrayList<Pair<Int, Float>>()
        for (k in 1 until band.size - 1) {
            val v = band[k]
            if (v - floor >= MIN_SNR_DB && v >= band[k - 1] && v > band[k + 1]) peaks += (lowBin + k) to (v - floor)
        }
        peaks.sortByDescending { it.second }
        val strongest = peaks.take(MAX_PEAKS)

        val matched = HashSet<Track>()
        val created = ArrayList<Track>()
        for ((bin, snr) in strongest) {
            val t = tracks.firstOrNull { it !in matched && abs(it.bin - bin) <= MATCH_BINS }
            if (t == null) {
                if (tracks.size + created.size < MAX_TRACKS) created += Track(bin.toFloat(), timeMs).also { it.snr = snr }
            } else {
                t.bin = t.bin * 0.7f + bin * 0.3f
                t.lastMs = timeMs
                t.hits++
                t.misses = 0
                t.snr = t.snr * 0.7f + snr * 0.3f
                matched += t
            }
        }
        for (t in tracks) {
            val heard = t in matched
            if (!heard) t.misses++
            t.push(heard)
        }
        tracks.removeAll { it.misses > MAX_MISSES }
        tracks += created

        val tones = tracks.filter { it.hits >= MIN_HITS && it.recentRate >= MIN_HIT_RATE }
            .map { UltrasoundTone(it.bin * binHz, it.snr, it.firstMs, it.lastMs) }
            .sortedByDescending { it.snrDb }
        return UltrasoundFrame(lowBin * binHz, highBin * binHz, band, floor, tones)
    }

    companion object {
        const val MIN_SNR_DB = 15f
        const val MAX_PEAKS = 6
        const val MAX_TRACKS = 12
        const val MATCH_BINS = 2f
        const val MAX_MISSES = 12
        const val MIN_HITS = 8
        const val MIN_HIT_RATE = 0.5f

        /** Blocks (~85 ms each) over which the hit rate is judged. */
        const val WINDOW = 16
        private const val WINDOW_MASK = (1 shl WINDOW) - 1
    }
}
