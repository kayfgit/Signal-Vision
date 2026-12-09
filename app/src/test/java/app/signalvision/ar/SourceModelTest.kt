package app.signalvision.ar

import kotlin.math.log10
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceModelTest {
    private val source = Vec3(3.5f, 1.8f, -2.5f) // a router across the room, on a shelf

    /** Simulated readings while walking a 3×3 m area around the origin, ±2 dB noise. */
    private fun walk(noiseDb: Int = 2, seed: Int = 7): List<Reading> {
        val rnd = Random(seed)
        val out = ArrayList<Reading>()
        for (i in 0..6) {
            for (j in 0..6) {
                val p = Vec3(-1.5f + i * 0.5f, 1.3f, -1.5f + j * 0.5f)
                val rssi = -40f - 25f * log10(p.distanceTo(source)) + rnd.nextInt(-noiseDb, noiseDb + 1)
                out += Reading(p, rssi.toInt())
            }
        }
        return out
    }

    @Test fun findsASourceOutsideTheWalkedArea() {
        val fit = SourceModel.fit(walk())
        assertNotNull(fit)
        fit!!
        val horizontal = Vec3(fit.position.x, 0f, fit.position.z).distanceTo(Vec3(source.x, 0f, source.z))
        assertTrue("horizontal error $horizontal m, fit at ${fit.position}", horizontal < 1.0f)
        assertTrue(fit.rmsDb < 3f)
    }

    @Test fun findsASourceInsideTheWalkedAreaDespiteNoise() {
        val inside = Vec3(0.4f, 1.0f, -0.6f)
        val rnd = Random(3)
        val readings = (0 until 80).map {
            val p = Vec3(rnd.nextFloat() * 4f - 2f, 1.2f + rnd.nextFloat() * 0.3f, rnd.nextFloat() * 4f - 2f)
            Reading(p, (-45f - 25f * log10(maxOf(p.distanceTo(inside), 0.3f)) + rnd.nextInt(-4, 5)).toInt())
        }
        val fit = SourceModel.fit(readings)!!
        val horizontal = Vec3(fit.position.x, 0f, fit.position.z).distanceTo(Vec3(inside.x, 0f, inside.z))
        assertTrue("horizontal error $horizontal m", horizontal < 0.6f)
    }

    @Test fun aFullTrailFitsQuickly() {
        // 400 readings over a 6×6 m flat: the most the trail keeps. Runs in the background about once a second.
        val rnd = Random(11)
        val readings = (0 until 400).map {
            val p = Vec3(rnd.nextFloat() * 6f - 3f, 1.3f, rnd.nextFloat() * 6f - 3f)
            Reading(p, (-40f - 25f * log10(p.distanceTo(source))).toInt() + rnd.nextInt(-3, 4))
        }
        SourceModel.fit(readings) // warm up
        val start = System.nanoTime()
        assertNotNull(SourceModel.fit(readings))
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 1500) // generous: CI machines vary
    }

    @Test fun predictionsFallWithDistance() {
        val fit = SourceModel.fit(walk(noiseDb = 0))!!
        val here = Vec3(0f, 1.3f, 0f)
        assertTrue(fit.predict(source) > fit.predict(here))
        // Where you walked, the model matches reality closely (readings are whole dBm, so within ~1.5 dB).
        assertEquals(-40f - 25f * log10(here.distanceTo(source)), fit.predict(here), 1.5f)
    }

    @Test fun saysWhatIsMissing() {
        val all = walk()
        assertEquals(FitProblem.TOO_FEW_READINGS, SourceModel.problem(all.take(5)))
        val tiny = all.map { Reading(it.position * 0.2f, it.rssi) }
        assertEquals(FitProblem.AREA_TOO_SMALL, SourceModel.problem(tiny))
        val line = (0 until 20).map { Reading(Vec3(it * 0.3f, 1.3f, 0f), -50 - it) }
        assertEquals(FitProblem.WALK_SIDEWAYS, SourceModel.problem(line))
        val flat = all.map { Reading(it.position, -60) }
        assertEquals(FitProblem.SIGNAL_TOO_FLAT, SourceModel.problem(flat))
        assertNull(SourceModel.fit(flat))
        assertNull(SourceModel.problem(all))
    }

    @Test fun displayStrengthIsPaleUntilTheSignalIsStrong() {
        assertEquals(0f, SourceModel.displayStrength(-90f), 0f)
        assertEquals(1f, SourceModel.displayStrength(-35f), 0f)
        val mid = SourceModel.displayStrength(-62.5f)
        assertTrue(mid in 0.3f..0.4f) // halfway in dBm is still fairly pale
    }
}
