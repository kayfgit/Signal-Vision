package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FinderTest {
    @Test fun strengthScale() {
        assertEquals(0f, Finder.strength(-110f), 0f)
        assertEquals(1f, Finder.strength(-20f), 0f)
        assertEquals(0.5f, Finder.strength(-67.5f), 0.001f)
    }

    private fun samples(vararg pairs: Pair<Long, Int>) = pairs.map { RssiSample(it.first, it.second) }

    @Test fun bluetoothGettingStrongerIsWarmer() {
        val s = samples(1000L to -80, 2000L to -79, 3000L to -81, 4000L to -78, 6000L to -70, 7000L to -69, 8000L to -71)
        assertEquals(Trend.WARMER, Finder.trend(s, 8500, SignalKind.BLE))
    }

    @Test fun bluetoothGettingWeakerIsColder() {
        val s = samples(1000L to -60, 2000L to -61, 3000L to -59, 6000L to -70, 7000L to -72, 8000L to -71)
        assertEquals(Trend.COLDER, Finder.trend(s, 8500, SignalKind.BLE))
    }

    @Test fun noiseIsSteadyAndTooFewSamplesIsUnknown() {
        val s = samples(1000L to -70, 2000L to -72, 3000L to -69, 6000L to -71, 7000L to -70, 8000L to -72)
        assertEquals(Trend.STEADY, Finder.trend(s, 8500, SignalKind.BLE))
        assertEquals(Trend.UNKNOWN, Finder.trend(samples(8000L to -50), 8500, SignalKind.BLE))
    }

    @Test fun wifiUsesLongerWindowsAndSingleScans() {
        val s = samples(0L to -80, 25_000L to -70)
        assertEquals(Trend.WARMER, Finder.trend(s, 30_000, SignalKind.WIFI))
    }

    @Test fun distanceGrowsAsSignalWeakens() {
        assertEquals(1f, Finder.distanceMeters(-59f, SignalKind.BLE), 0.01f)
        assertEquals(1f, Finder.distanceMeters(-45f, SignalKind.BLE, txPower = -4), 0.01f)
        val near = Finder.distanceMeters(-50f, SignalKind.WIFI)
        val far = Finder.distanceMeters(-80f, SignalKind.WIFI)
        assertTrue(far > near * 5)
    }
}
