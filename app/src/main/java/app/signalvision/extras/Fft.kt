package app.signalvision.extras

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/** In-place radix-2 FFT and helpers. Sizes must be powers of two. */
object Fft {

    fun isPowerOfTwo(n: Int) = n > 0 && (n and (n - 1)) == 0

    /** Transforms ([re], [im]) in place. */
    fun transform(re: FloatArray, im: FloatArray) {
        val n = re.size
        require(isPowerOfTwo(n) && im.size == n) { "size must be a power of two" }
        // Bit-reversal permutation.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]
                re[i] = re[j]
                re[j] = t
                t = im[i]
                im[i] = im[j]
                im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var start = 0
            while (start < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val a = start + k
                    val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                start += len
            }
            len = len shl 1
        }
    }

    /** Hann window coefficients. */
    fun hann(n: Int) = FloatArray(n) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))).toFloat() }

    /** 10·log10 of power, floored so silence doesn't give -infinity. */
    fun db(power: Float): Float = 10f * log10(power.coerceAtLeast(1e-20f))
}
