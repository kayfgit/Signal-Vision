package app.signalvision.ui.ar

import app.signalvision.ar.DepthMath
import app.signalvision.ar.SurfaceCloud
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Finds surfaces in each camera frame and adds them to the [cloud]: from ARCore's depth image when the
 * phone supports it (dense: walls, floor, furniture) and always from its tracked feature points (sparse:
 * only on detailed, textured spots).
 */
internal class SurfaceScanner(private val cloud: SurfaceCloud) {
    private var now = 0f

    private val pose = FloatArray(16)
    private val focal = FloatArray(2)
    private val principal = FloatArray(2)
    private var frameNo = 0

    /** Adds this frame's surface points, stamped with [timeSec]. */
    fun ingest(frame: Frame, useDepth: Boolean, timeSec: Float) {
        now = timeSec
        frameNo++
        if (useDepth && frameNo % 2 == 0) addDepth(frame)
        if (frameNo % 3 == 0) addFeaturePoints(frame)
    }

    private fun addDepth(frame: Frame) {
        val image = try {
            frame.acquireDepthImage16Bits()
        } catch (_: NotYetAvailableException) {
            return
        } catch (_: IllegalStateException) {
            return // depth not enabled on this session
        }
        image.use { img ->
            val w = img.width
            val h = img.height
            val plane = img.planes[0]
            val buf = plane.buffer.order(ByteOrder.LITTLE_ENDIAN)
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val camera = frame.camera
            val intrinsics = camera.textureIntrinsics
            intrinsics.getFocalLength(focal, 0)
            intrinsics.getPrincipalPoint(principal, 0)
            val dims = intrinsics.imageDimensions
            // The depth image is a scaled-down version of the camera image.
            val sx = w.toFloat() / dims[0]
            val sy = h.toFloat() / dims[1]
            val fx = focal[0] * sx
            val fy = focal[1] * sy
            val cx = principal[0] * sx
            val cy = principal[1] * sy
            camera.pose.toMatrix(pose, 0)
            val step = max(1, sqrt(w * h / SAMPLES_PER_FRAME.toFloat()).toInt())
            val offset = (frameNo / 2) % step // sample different pixels each time
            var v = offset
            while (v < h) {
                var u = offset
                while (u < w) {
                    val mm = buf.getShort(v * rowStride + u * pixelStride).toInt() and 0xFFFF
                    if (mm in MIN_DEPTH_MM..MAX_DEPTH_MM) {
                        val p = DepthMath.unproject(u + 0.5f, v + 0.5f, mm / 1000f, fx, fy, cx, cy, pose)
                        cloud.add(p.x, p.y, p.z, now)
                    }
                    u += step
                }
                v += step
            }
        }
    }

    private fun addFeaturePoints(frame: Frame) {
        frame.acquirePointCloud().use { pc ->
            val b = pc.points
            while (b.remaining() >= 4) {
                val x = b.get()
                val y = b.get()
                val z = b.get()
                if (b.get() >= MIN_CONFIDENCE) cloud.add(x, y, z, now)
            }
        }
    }

    private companion object {
        const val SAMPLES_PER_FRAME = 1500
        const val MIN_DEPTH_MM = 250
        const val MAX_DEPTH_MM = 5000 // further than this, ARCore depth gets too noisy
        const val MIN_CONFIDENCE = 0.3f
    }
}
