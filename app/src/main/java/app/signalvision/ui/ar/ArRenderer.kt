package app.signalvision.ui.ar

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Display
import app.signalvision.ar.Vec3
import app.signalvision.locate.LocateEstimate
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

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
    /** Infrared lights in the picture (when the IR layer is on). */
    val irSpots: List<IrSpot> = emptyList()
)

/**
 * Runs on the GL thread: feeds ARCore, draws the camera image (black and white with the likely source
 * in colour while the glow is on, see [BackgroundRenderer]) and reports the phone's pose for each
 * frame. Labels and markers are drawn by Compose on top. [estimate] gives the locator's latest belief.
 */
internal class ArRenderer(
    private val display: () -> Display?,
    private val estimate: () -> LocateEstimate?,
    private val onFrame: (ArFrame) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var session: Session? = null

    /** Whether the session has ARCore depth turned on, so walls can hide the glow. */
    @Volatile var useDepth = false

    /** The "signal glow" layer. */
    @Volatile var glowOn = true

    /** The IR lights layer. */
    val ir = IrLayer()

    private val startNanos = System.nanoTime()
    private val pose = FloatArray(16)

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
        textureBoundTo = null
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
        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        var position = Vec3.ZERO
        var forward = Vec3(0f, 0f, -1f)
        var up = Vec3(0f, 1f, 0f)
        if (tracking) {
            camera.getViewMatrix(view, 0)
            camera.getProjectionMatrix(proj, 0, 0.05f, 100f)
            val p = camera.displayOrientedPose
            p.toMatrix(pose, 0)
            position = Vec3(p.tx(), p.ty(), p.tz())
            val z = p.zAxis
            val y = p.yAxis
            forward = Vec3(-z[0], -z[1], -z[2]) // the camera looks along -Z
            up = Vec3(y[0], y[1], y[2])
        }
        val glow = if (glowOn && tracking) {
            val e = estimate()
            BackgroundRenderer.Glow(
                heat = e?.heat,
                pose = pose,
                proj = proj,
                useDepth = useDepth,
                fallbackDepthM = (e?.position?.distanceTo(position) ?: FALLBACK_DEPTH_M).coerceIn(0.5f, 20f),
                timeSec = clock()
            )
        } else {
            null
        }
        background.draw(frame, glow)
        val irSpots = ir.onFrame(frame)
        val hint = when {
            tracking -> null

            camera.trackingState == TrackingState.PAUSED -> when (camera.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark. Turn on a light"
                TrackingFailureReason.EXCESSIVE_MOTION -> "Slow down"
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point at something with more detail"
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "Camera is busy in another app"
                else -> "Move the phone slowly"
            }

            else -> "Tracking lost"
        }
        onFrame(ArFrame(tracking, hint, view.copyOf(), proj.copyOf(), position, forward, up, width, height, irSpots))
    }

    /** Seconds since the renderer started (for the glow's pulse). */
    private fun clock(): Float = (System.nanoTime() - startNanos) / 1e9f

    private companion object {
        /** Where there's no estimate yet, metres. */
        const val FALLBACK_DEPTH_M = 3f
    }
}
