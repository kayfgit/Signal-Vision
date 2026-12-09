package app.signalvision.extras

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UltrasoundDetectorTest {
    private val rate = 48_000
    private val n = 4096

    private fun block(index: Int, rnd: Random, toneHz: Float?, amp: Float = 0.02f, noise: Float = 0.02f) = FloatArray(n) { i ->
        val t = (index * n + i).toDouble() / rate
        val tone = if (toneHz == null) 0.0 else amp * sin(2 * PI * toneHz * t)
        (tone + (rnd.nextFloat() * 2 - 1) * noise).toFloat()
    }

    private fun run(blocks: Int, tone: (Int) -> Float?): List<UltrasoundTone> {
        val d = UltrasoundDetector(rate, n)
        val rnd = Random(7)
        var last: UltrasoundFrame? = null
        for (b in 0 until blocks) last = d.process(block(b, rnd, tone(b)), b * 85L)
        return last!!.tones
    }

    @Test
    fun `fft finds a pure tone in the right bin`() {
        val re = FloatArray(1024) { i -> sin(2 * PI * 64 * i / 1024).toFloat() }
        val im = FloatArray(1024)
        Fft.transform(re, im)
        val mags = FloatArray(512) { hypot(re[it], im[it]) }
        assertEquals(64, mags.indices.maxBy { mags[it] })
        assertEquals(512f, mags[64], 1f)
    }

    @Test
    fun `a steady 19 kHz beacon is reported`() {
        val tones = run(20) { 19_000f }
        assertEquals(1, tones.size)
        assertEquals(19_000f, tones[0].frequencyHz, 15f)
        assertTrue(tones[0].snrDb > 15f)
    }

    @Test
    fun `background noise alone reports nothing`() {
        assertTrue(run(40) { null }.isEmpty())
    }

    @Test
    fun `an audible tone is outside the band`() {
        assertTrue(run(20) { 15_000f }.isEmpty())
    }

    @Test
    fun `a short burst is not enough`() {
        assertTrue(run(20) { if (it in 5..7) 20_000f else null }.isEmpty())
    }

    @Test
    fun `a tone heard only now and then is not a beacon`() {
        // Heard in 1 block out of 3: well under half the time.
        assertTrue(run(60) { if (it % 3 == 0) 19_500f else null }.isEmpty())
    }

    @Test
    fun `a tone that was steady but is now only heard now and then drops out`() {
        assertTrue(run(70) { if (it < 30 || it % 4 == 0) 21_000f else null }.isEmpty())
    }

    @Test
    fun `a beacon that pulses on and off is still found`() {
        val tones = run(30) { if ((it / 2) % 2 == 0) 18_500f else null }
        assertEquals(1, tones.size)
        assertTrue(abs(tones[0].frequencyHz - 18_500f) < 15f)
    }
}
