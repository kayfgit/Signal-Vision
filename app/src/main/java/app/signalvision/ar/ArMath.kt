package app.signalvision.ar

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** A point or direction in AR world space, in metres. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = Vec3(x * k, y * k, z * k)
    fun distanceTo(o: Vec3): Float = (this - o).length()
    fun length(): Float = sqrt(x * x + y * y + z * z)

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
    }
}

/** Where a world point lands on screen. [depth] is its distance in front of the camera, in metres. */
data class ScreenPoint(val x: Float, val y: Float, val depth: Float)

/** A point shown at the screen edge because it's off-screen or behind you, with the direction to turn. */
data class EdgePoint(val x: Float, val y: Float, val angleRadians: Float)

/**
 * World → screen maths for the AR overlay, using the column-major 4×4 view and projection matrices
 * ARCore (and OpenGL) use.
 */
object ArMath {

    /** proj × view × (point, 1), as clip coordinates (x, y, z, w). */
    fun clip(point: Vec3, view: FloatArray, proj: FloatArray): FloatArray {
        val v = mul(view, floatArrayOf(point.x, point.y, point.z, 1f))
        return mul(proj, v)
    }

    /** Screen position of [point], or null if it's behind the camera or outside the screen. */
    fun project(point: Vec3, view: FloatArray, proj: FloatArray, width: Float, height: Float): ScreenPoint? {
        val c = clip(point, view, proj)
        val w = c[3]
        if (w <= 0.01f) return null
        val nx = c[0] / w
        val ny = c[1] / w
        if (nx < -1.2f || nx > 1.2f || ny < -1.2f || ny > 1.2f) return null
        return ScreenPoint((nx + 1f) / 2f * width, (1f - ny) / 2f * height, w)
    }

    /** On-screen radius in pixels of a sphere of [radiusMeters] at [depth] metres. */
    fun screenRadius(radiusMeters: Float, depth: Float, proj: FloatArray, height: Float): Float =
        radiusMeters * proj[5] / depth * height / 2f

    /**
     * For a point that isn't visible: where on the screen edge (inset by [inset] px) to draw an arrow
     * pointing towards it. Returns null when the point is on screen.
     */
    fun edge(point: Vec3, view: FloatArray, proj: FloatArray, width: Float, height: Float, inset: Float): EdgePoint? {
        val c = clip(point, view, proj)
        val w = c[3]
        if (w > 0.01f && abs(c[0] / w) <= 1f && abs(c[1] / w) <= 1f) return null
        // Direction from the screen centre, with screen y pointing down. Behind the camera it's mirrored.
        var dx = c[0]
        var dy = -c[1]
        if (w < 0f) {
            dx = -dx
            dy = -dy
        }
        if (abs(dx) < 1e-4f && abs(dy) < 1e-4f) dy = 1f // straight behind: point down ("turn around")
        val len = sqrt(dx * dx + dy * dy)
        dx /= len
        dy /= len
        val halfW = width / 2f - inset
        val halfH = height / 2f - inset
        val t = minOf(if (abs(dx) > 1e-6f) halfW / abs(dx) else Float.MAX_VALUE, if (abs(dy) > 1e-6f) halfH / abs(dy) else Float.MAX_VALUE)
        return EdgePoint(width / 2f + dx * t, height / 2f + dy * t, atan2(dy, dx))
    }

    private fun mul(m: FloatArray, v: FloatArray) = FloatArray(4) { i ->
        m[i] * v[0] + m[4 + i] * v[1] + m[8 + i] * v[2] + m[12 + i] * v[3]
    }
}
