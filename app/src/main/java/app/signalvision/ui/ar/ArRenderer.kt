package app.signalvision.ui.ar

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Display
import app.signalvision.ar.SignalField
import app.signalvision.ar.SurfaceCloud
import app.signalvision.ar.Vec3
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.min

/** What the AR overlay needs from one camera frame. */
class ArFrame(
    val tracking: Boolean,
    /** Why tracking isn't working, in plain words, or null. */
    val hint: String?,
    val view: FloatArray,
    val proj: FloatArray,
    /** Phone position and orientation in the AR world (metres). */
    val position: Vec3,
    val forward: Vec3,
    val up: Vec3,
    val width: Int,
    val height: Int,
    /** Surface dots found so far. */
    val surfaces: Int,
    /** Infrared lights in the picture (when the IR layer is on). */
    val irSpots: List<IrSpot> = emptyList()
)

/** Where the dot colours come from: replaced (not changed) whenever the estimate updates. */
interface SurfaceColours {
    val field: SignalField
}

/**
 * Runs on the GL thread: feeds ARCore, draws the camera image, collects the surface dots and draws them
 * coloured by [colours], and reports the phone's pose for each frame. Labels and markers are drawn by
 * Compose on top.
 */
internal class ArRenderer(
    private val display: () -> Display?,
    private val colours: SurfaceColours,
    private val onFrame: (ArFrame) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var session: Session? = null

    /** Whether the session has ARCore depth turned on (dense dots) or only feature points (sparse). */
    @Volatile var useDepth = false

    /** Whether the surface dots are drawn (the "signal on surfaces" layer). */
    @Volatile var drawSurfaces = true

    /** The IR lights layer. */
    val ir = IrLayer()

    @Volatile private var clearRequested = false

    private val cloud = SurfaceCloud()
    private val scanner = SurfaceScanner(cloud)
    private val dots = PointCloudRenderer(cloud)
    private var sweepField: SignalField? = null
    private val startNanos = System.nanoTime()
    private var sweepCursor = 0

    private val background = BackgroundRenderer()
    private var textureBoundTo: Session? = null
    private var width = 1
    private var height = 1
    private var rotation = -1
    private var geometryDirty = true
    private val view = FloatArray(16)
    private val proj = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        background.create()
        dots.create()
        textureBoundTo = null
    }

    /** Forgets the surface dots, e.g. for a new session whose world coordinates don't match. */
    fun clearSurfaces() {
        clearRequested = true
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h)
        width = w
        height = h
        geometryDirty = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        if (textureBoundTo !== s) {
            s.setCameraTextureName(background.textureId)
            textureBoundTo = s
            geometryDirty = true
        }
        val rot = display()?.rotation ?: 0
        if (geometryDirty || rot != rotation) {
            s.setDisplayGeometry(rot, width, height)
            rotation = rot
            geometryDirty = false
        }
        val frame = try {
            s.update()
        } catch (_: Exception) {
            return // camera not available or session paused; try again next frame
        }
        background.draw(frame)

        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        var position = Vec3.ZERO
        var forward = Vec3(0f, 0f, -1f)
        var up = Vec3(0f, 1f, 0f)
        if (tracking) {
            camera.getViewMatrix(view, 0)
            camera.getProjectionMatrix(proj, 0, 0.05f, 100f)
            val pose = camera.displayOrientedPose
            position = Vec3(pose.tx(), pose.ty(), pose.tz())
            val z = pose.zAxis
            val y = pose.yAxis
            forward = Vec3(-z[0], -z[1], -z[2]) // the camera looks along -Z
            up = Vec3(y[0], y[1], y[2])
            if (drawSurfaces) {
                updateSurfaces(frame)
                dots.draw(view, proj, height, clock())
            }
        }
        val irSpots = ir.onFrame(frame)
        val hint = when {
            tracking -> null

            camera.trackingState == TrackingState.PAUSED -> when (camera.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark to track. Turn on a light."
                TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast. Slow down."
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point at something with more detail than a blank wall."
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera is busy in another app."
                else -> "Move the phone slowly to start tracking."
            }

            else -> "Tracking stopped."
        }
        onFrame(ArFrame(tracking, hint, view.copyOf(), proj.copyOf(), position, forward, up, width, height, cloud.count, irSpots))
    }

    private fun updateSurfaces(frame: Frame) {
        if (clearRequested) {
            clearRequested = false
            cloud.clear()
            sweepCursor = 0
        }
        val before = cloud.count
        scanner.ingest(frame, useDepth, clock())
        val field = colours.field
        if (field !== sweepField) {
            // A new estimate: recolour everything, a slice per frame so the view stays smooth.
            sweepField = field
            sweepCursor = 0
        }
        cloud.recolor(before, cloud.count, field::levelAt)
        if (sweepCursor < before) {
            val end = min(before, sweepCursor + RECOLOR_PER_FRAME)
            cloud.recolor(sweepCursor, end, field::levelAt)
            sweepCursor = end
        }
    }

    /** Seconds since the renderer started (for dot flashes and the glow's pulse). */
    private fun clock(): Float = (System.nanoTime() - startNanos) / 1e9f

    private companion object {
        const val RECOLOR_PER_FRAME = 6000
    }
}
