package app.signalvision.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoTest {
    @Test fun distanceOneDegreeLatitude() {
        assertEquals(111_195.0, Geo.distance(0.0, 0.0, 1.0, 0.0), 50.0)
    }

    @Test fun bearingCardinals() {
        assertEquals(0.0, Geo.bearing(0.0, 0.0, 1.0, 0.0), 1e-6)
        assertEquals(90.0, Geo.bearing(0.0, 0.0, 0.0, 1.0), 1e-6)
        assertEquals(180.0, Geo.bearing(1.0, 0.0, 0.0, 0.0), 1e-6)
    }

    @Test fun destinationRoundTrip() {
        val (lat, lon) = Geo.destination(-23.55, -46.63, 60.0, 250.0)
        assertEquals(250.0, Geo.distance(-23.55, -46.63, lat, lon), 0.5)
        assertEquals(60.0, Geo.bearing(-23.55, -46.63, lat, lon), 0.1)
    }

    @Test fun formatting() {
        assertEquals("85 m", Geo.formatDistance(85.4))
        assertEquals("1.2 km", Geo.formatDistance(1234.0).replace(',', '.'))
        assertEquals("12 km", Geo.formatDistance(12_500.0))
    }
}
