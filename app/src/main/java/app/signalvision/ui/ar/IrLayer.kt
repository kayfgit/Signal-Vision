package app.signalvision.ui.ar

import app.signalvision.detect.Candidate
import app.signalvision.detect.Frame as SpotFrame
import app.signalvision.detect.ScanMode
import app.signalvision.detect.SpotDetector
import app.signalvision.detect.SpotTracker
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame as ArCoreFrame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** An infrared light found in the camera picture, in screen pixels. */
data class IrSpot(val x: Float, val y: Float, val confidence: Float)

/**
 * The AR view's IR layer: runs the IR/Lens tab's spot detector on ARCore's camera images, so the
 * steady white or purple dots of night-vision LEDs show up in the AR view too. Images are analysed in
 * memory and dropped; nothing is stored.
 *
 * [onFrame] is called on the GL thread; detection runs on a worker so the view stays smooth.
 */
internal class IrLayer {

    @Volatile var enabled = false

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ar-ir").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }
    private val busy = AtomicBoolean(false)
    private val detector = SpotDetector()

    // Worker thread only.
    private var tracker = SpotTracker(ScanMode.IR)

    /** Confirmed lights in camera-image pixels: x0, y0, x1, y1… with matching confidences. */
    @Volatile private var latest: Pair<FloatArray, FloatArray> = EMPTY

    @Volatile private var resetRequested = false

    private var frames = 0

    fun reset() {
        resetRequested = true
        latest = EMPTY
    }

    fun close() {
        worker.shutdownNow()
    }

    /** GL thread. Starts a detection every few frames and returns the latest lights on screen. */
    fun onFrame(frame: ArCoreFrame): List<IrSpot> {
        if (!enabled) {
            if (latest !== EMPTY) reset()
            return emptyList()
        }
        if (++frames % EVERY_N_FRAMES == 0 && busy.compareAndSet(false, true)) {
            if (!submit(frame)) busy.set(false)
        }
        val (points, conf) = latest
        if (conf.isEmpty()) return emptyList()
        val view = FloatArray(points.size)
        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, points, Coordinates2d.VIEW, view)
        return List(conf.size) { i -> IrSpot(view[2 * i], view[2 * i + 1], conf[i]) }
    }

    private fun submit(frame: ArCoreFrame): Boolean {
        val image = try {
            frame.acquireCameraImage()
        } catch (_: NotYetAvailableException) {
            return false
        } catch (_: IllegalStateException) {
            return false
        }
        val small: SpotFrame
        val width: Int
        val height: Int
        try {
            width = image.width
            height = image.height
            val p = image.planes
            small = SpotFrame.fromYuv420(
                width,
                height,
                p[0].buffer,
                p[0].rowStride,
                p[0].pixelStride,
                p[1].buffer,
                p[2].buffer,
                p[1].rowStride,
                p[1].pixelStride
            )
        } finally {
            image.close()
        }
        return try {
            worker.execute {
                try {
                    if (resetRequested) {
                        tracker = SpotTracker(ScanMode.IR)
                        resetRequested = false
                    }
                    val shown = tracker.update(detector.detect(small)).filter { it.confidence >= SpotTracker.KEEP_CONFIDENCE }
                    if (enabled) latest = toPixels(shown, width, height)
                } finally {
                    busy.set(false)
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    private fun toPixels(c: List<Candidate>, width: Int, height: Int): Pair<FloatArray, FloatArray> {
        val points = FloatArray(c.size * 2)
        c.forEachIndexed { i, s ->
            points[2 * i] = s.x * width
            points[2 * i + 1] = s.y * height
        }
        return points to FloatArray(c.size) { c[it].confidence }
    }

    private companion object {
        const val EVERY_N_FRAMES = 2
        val EMPTY = FloatArray(0) to FloatArray(0)
    }
}
