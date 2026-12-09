package app.signalvision.log

import app.signalvision.data.Geo
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalFrameTest {
    @Test fun metresMatchGreatCircleDistance() {
        val f = LocalFrame(-23.55, -46.63) // São Paulo
        val (lat, lon) = Geo.destination(-23.55, -46.63, 45.0, 100.0)
        val e = f.eastOf(lon)
        val n = f.northOf(lat)
        assertEquals(70.7f, e, 0.3f)
        assertEquals(70.7f, n, 0.3f)
        assertEquals(lat, f.lat(n), 1e-7)
        assertEquals(lon, f.lon(e), 1e-7)
    }
}
