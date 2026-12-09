package app.signalvision.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class DepthMathTest {
    private val identity = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }

    private fun assertVec(e: Vec3, a: Vec3) {
        assertEquals("x", e.x, a.x, 0.001f)
        assertEquals("y", e.y, a.y, 0.001f)
        assertEquals("z", e.z, a.z, 0.001f)
    }

    @Test fun centrePixelIsStraightAhead() {
        assertVec(Vec3(0f, 0f, -2f), DepthMath.unproject(80f, 60f, 2f, 100f, 100f, 80f, 60f, identity))
    }

    @Test fun rightAndDownInTheImageAreRightAndDownInTheWorld() {
        val p = DepthMath.unproject(130f, 110f, 2f, 100f, 100f, 80f, 60f, identity)
        assertVec(Vec3(1f, -1f, -2f), p)
    }

    @Test fun cameraPoseMovesAndTurnsThePoint() {
        // Camera 1 m up, turned 90° to the left (looking along −x).
        val pose = floatArrayOf(
            0f, 0f, -1f, 0f, // x axis -> -z
            0f, 1f, 0f, 0f, // y axis
            1f, 0f, 0f, 0f, // z axis -> +x
            0f, 1f, 0f, 1f // translation
        )
        assertVec(Vec3(-2f, 1f, 0f), DepthMath.unproject(80f, 60f, 2f, 100f, 100f, 80f, 60f, pose))
    }
}
