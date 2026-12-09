package app.signalvision.ui.ar

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Display
import app.signalvision.ar.Vec3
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
    val height: Int
)

/**
 * Runs on the GL thread: feeds ARCore, draws the camera image and reports the phone's pose for each
 * frame. The signal overlay itself is drawn by Compose on top.
 */
internal class ArRenderer(private val display: () -> Display?, private val onFrame: (ArFrame) -> Unit) : GLSurfaceView.Renderer {

    @Volatile var session: Session? = null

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
        }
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
        onFrame(ArFrame(tracking, hint, view.copyOf(), proj.copyOf(), position, forward, up, width, height))
    }
}
