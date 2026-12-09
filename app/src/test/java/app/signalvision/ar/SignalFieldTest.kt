package app.signalvision.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalFieldTest {
    @Test fun nothingKnownIsUnknown() {
        assertEquals(SurfaceCloud.UNKNOWN, SignalField.EMPTY.levelAt(0f, 0f, 0f))
    }

    @Test fun beforeAFitOnlySpotsNearReadingsGetALevel() {
        val f = SignalField(null, listOf(Reading(Vec3(0f, 1f, 0f), -40), Reading(Vec3(1f, 1f, 0f), -80)))
        assertEquals(SurfaceCloud.UNKNOWN, f.levelAt(5f, 1f, 0f))
        assertTrue(f.levelAt(0f, 1f, 0f) > -45f) // right at the strong reading
        assertTrue(f.levelAt(1f, 1f, 0f) < -75f) // right at the weak one
    }

    @Test fun aFitGivesTheModelsPredictionEverywhere() {
        val fit = SourceFit(Vec3(2f, 1f, -2f), rssiAt1m = -40f, exponent = 2.5f, rmsDb = 2f, readings = 30)
        val f = SignalField(fit, emptyList())
        val near = f.levelAt(2f, 1f, -1.5f)
        val far = f.levelAt(-6f, 1f, 6f)
        assertTrue(near > far)
        assertEquals(fit.predict(-6f, 1f, 6f), far, 0.001f)
    }
}
