package app.signalvision.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CompassTest {
    @Test fun phoneHeldUprightLookingNorth() {
        // Device x = east, device y = up, device z = south (the screen faces you, the camera faces north).
        val r = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f
        )
        assertEquals(0f, Compass.azimuthOf(r), 0.01f)
    }

    @Test fun phoneHeldUprightLookingEast() {
        // Device x = south, device y = up, device z = west.
        val r = floatArrayOf(
            0f, 0f, -1f,
            -1f, 0f, 0f,
            0f, 1f, 0f
        )
        assertEquals(90f, Compass.azimuthOf(r), 0.01f)
    }

    @Test fun lyingFlatUsesTheTopEdge() {
        // Identity: device axes = world axes, top edge points north, camera looks down.
        val r = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        assertEquals(0f, Compass.azimuthOf(r), 0.01f)
    }

    @Test fun normalizes() {
        assertEquals(350f, Compass.normalize(-10f), 0.001f)
        assertEquals(10f, Compass.normalize(370f), 0.001f)
    }
}
