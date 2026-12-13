package app.signalvision.ar

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

/** The glow's pixel-to-room maths: a point drawn on screen comes back to where it was. */
class ScreenDepthTest {
    private fun assertVec(e: Vec3, a: Vec3) {
        assertEquals("x", e.x, a.x, 0.002f)
        assertEquals("y", e.y, a.y, 0.002f)
        assertEquals("z", e.z, a.z, 0.002f)
    }

    /** A perspective projection like ARCore's, slightly off-centre (lens not centred on the sensor). */
    private val proj = floatArrayOf(
        1.9f, 0f, 0f, 0f,
        0f, 1.05f, 0f, 0f,
        0.03f, -0.02f, -1.001f, -1f,
        0f, 0f, -0.1f, 0f
    )

    /** Camera at (1, 1.4, 2), turned 30° to the left and tilted 10° down (column-major). */
    private val pose: FloatArray = run {
        val yaw = Math.toRadians(30.0)
        val pitch = Math.toRadians(-10.0)
        // R = Ry(yaw) · Rx(pitch); columns are the camera's axes in the world.
        val cy = cos(yaw).toFloat()
        val sy = sin(yaw).toFloat()
        val cp = cos(pitch).toFloat()
        val sp = sin(pitch).toFloat()
        floatArrayOf(
            cy, 0f, -sy, 0f,
            sy * sp, cp, cy * sp, 0f,
            sy * cp, -sp, cy * cp, 0f,
            1f, 1.4f, 2f, 1f
        )
    }

    /** The inverse of a rotation-plus-translation matrix: the view matrix. */
    private fun invert(m: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0..2) for (c in 0..2) out[c * 4 + r] = m[r * 4 + c]
        for (r in 0..2) out[12 + r] = -(out[r] * m[12] + out[4 + r] * m[13] + out[8 + r] * m[14])
        out[15] = 1f
        return out
    }

    @Test
    fun aPointOnScreenComesBackToWhereItWas() {
        val view = invert(pose)
        for (p in listOf(Vec3(0f, 1f, -1f), Vec3(-2f, 0.2f, 0.5f), Vec3(0.5f, 2.5f, -3f))) {
            val c = ArMath.clip(p, view, proj)
            val depth = c[3] // distance along the view direction
            val back = DepthMath.fromScreen(c[0] / c[3], c[1] / c[3], depth, pose, proj)
            assertVec(p, back)
        }
    }

    @Test
    fun theScreenCentreLooksStraightAhead() {
        val identity = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }
        val centred = proj.copyOf().also {
            it[8] = 0f
            it[9] = 0f
        }
        assertVec(Vec3(0f, 0f, -3f), DepthMath.fromScreen(0f, 0f, 3f, identity, centred))
    }
}
