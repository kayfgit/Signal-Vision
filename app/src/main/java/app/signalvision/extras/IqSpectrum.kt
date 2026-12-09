package app.signalvision.extras

/**
 * Power spectrum of rtl_tcp I/Q samples (unsigned bytes, centred on 127.5), with the tuned frequency in
 * the middle: bin 0 is centre − rate/2, the last bin centre + rate/2. Successive spectra are averaged
 * so noise settles and steady signals stand out.
 */
class IqSpectrum(val size: Int = 1024, private val averaging: Float = 0.3f) {
    private val window = Fft.hann(size)
    private val re = FloatArray(size)
    private val im = FloatArray(size)
    private var avg: FloatArray? = null

    init {
        require(Fft.isPowerOfTwo(size))
    }

    fun reset() {
        avg = null
    }

    /** Adds [size] I/Q pairs from [iq] starting at byte [offset]; returns the averaged spectrum in dB. */
    fun add(iq: ByteArray, offset: Int = 0): FloatArray {
        require(iq.size - offset >= size * 2)
        for (k in 0 until size) {
            val i = ((iq[offset + 2 * k].toInt() and 0xFF) - 127.5f) / 127.5f
            val q = ((iq[offset + 2 * k + 1].toInt() and 0xFF) - 127.5f) / 127.5f
            re[k] = i * window[k]
            im[k] = q * window[k]
        }
        Fft.transform(re, im)
        val half = size / 2
        val out = avg ?: FloatArray(size) { Float.NaN }
        for (k in 0 until size) {
            val src = (k + half) % size // swap halves: negative frequencies first
            val db = Fft.db((re[src] * re[src] + im[src] * im[src]) / size)
            out[k] = if (out[k].isNaN()) db else out[k] + (db - out[k]) * averaging
        }
        avg = out
        return out.copyOf()
    }

    /** Frequency of bin [k] for a dongle tuned to [centerHz] at [sampleRate]. */
    fun frequencyOf(k: Int, centerHz: Long, sampleRate: Int): Double = centerHz + (k - size / 2).toDouble() * sampleRate / size
}
