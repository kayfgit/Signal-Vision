package app.signalvision.ar

import kotlin.math.PI
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArMathTest {
    private val identity = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }

    /** Same as android.opengl.Matrix.perspectiveM. */
    private fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(fovYDeg * PI.toFloat() / 360f)
        return FloatArray(16).also {
            it[0] = f / aspect
            it[5] = f
            it[10] = (far + near) / (near - far)
            it[11] = -1f
            it[14] = 2f * far * near / (near - far)
        }
    }

    private val proj = perspective(60f, 1080f / 2400f, 0.05f, 100f)

    @Test fun pointStraightAheadIsInTheMiddle() {
        val p = ArMath.project(Vec3(0f, 0f, -2f), identity, proj, 1080f, 2400f)!!
        assertEquals(540f, p.x, 0.5f)
        assertEquals(1200f, p.y, 0.5f)
        assertEquals(2f, p.depth, 0.001f)
    }

    @Test fun rightIsRightAndUpIsUp() {
        val p = ArMath.project(Vec3(0.2f, 0.3f, -2f), identity, proj, 1080f, 2400f)!!
        assertTrue(p.x > 540f)
        assertTrue(p.y < 1200f)
    }

    @Test fun behindTheCameraIsNotDrawn() {
        assertNull(ArMath.project(Vec3(0f, 0f, 2f), identity, proj, 1080f, 2400f))
    }

    @Test fun cameraMovementShiftsTheView() {
        // Camera moved 20 cm to the right: the view matrix translates the world 20 cm left.
        val view = identity.copyOf().also { it[12] = -0.2f }
        val p = ArMath.project(Vec3(0f, 0f, -2f), view, proj, 1080f, 2400f)!!
        assertTrue(p.x < 540f)
    }

    @Test fun fartherSpheresLookSmaller() {
        val near = ArMath.screenRadius(0.06f, 1f, proj, 2400f)
        val far = ArMath.screenRadius(0.06f, 4f, proj, 2400f)
        assertEquals(near / 4f, far, 0.01f)
    }

    @Test fun edgeArrowPointsTowardsOffScreenPoints() {
        assertNull(ArMath.edge(Vec3(0f, 0f, -2f), identity, proj, 1080f, 2400f, 40f))
        val right = ArMath.edge(Vec3(5f, 0f, -2f), identity, proj, 1080f, 2400f, 40f)!!
        assertEquals(1040f, right.x, 0.5f)
        assertEquals(0f, right.angleRadians, 0.01f)
        val behind = ArMath.edge(Vec3(0f, 0f, 3f), identity, proj, 1080f, 2400f, 40f)
        assertNotNull(behind)
        assertEquals(2360f, behind!!.y, 0.5f) // straight behind: arrow at the bottom
    }
}
