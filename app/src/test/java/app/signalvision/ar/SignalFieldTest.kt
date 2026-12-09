package app.signalvision.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalFieldTest {
    @Test fun nothingKnownIsPale() {
        assertEquals(SurfaceCloud.UNKNOWN, SignalField.EMPTY.strengthAt(0f, 0f, 0f))
    }

    @Test fun beforeAFitOnlySpotsNearReadingsGetColour() {
        val f = SignalField(null, listOf(Reading(Vec3(0f, 1f, 0f), -40), Reading(Vec3(1f, 1f, 0f), -80)))
        assertEquals(SurfaceCloud.UNKNOWN, f.strengthAt(5f, 1f, 0f))
        assertTrue(f.strengthAt(0f, 1f, 0f) > 0.8f) // right at the strong reading
        assertTrue(f.strengthAt(1f, 1f, 0f) < 0.1f) // right at the weak one
    }

    @Test fun aFitColoursEverywhereAndPeaksAtTheSource() {
        val fit = SourceFit(Vec3(2f, 1f, -2f), rssiAt1m = -40f, exponent = 2.5f, rmsDb = 2f, readings = 30)
        val f = SignalField(fit, emptyList())
        val near = f.strengthAt(2f, 1f, -1.5f)
        val far = f.strengthAt(-6f, 1f, 6f)
        assertTrue(near > far)
        assertTrue(far >= 0f)
    }
}
