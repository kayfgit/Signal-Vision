package app.signalvision.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import app.signalvision.ar.Vec3
import app.signalvision.locate.DeadReckoning
import app.signalvision.locate.StepDetector
import app.signalvision.ui.locate.LocateState
import app.signalvision.ui.locate.PhonePose
import kotlin.math.sqrt

/**
 * The phone's pose from its motion sensors, for Locate without the camera: which way it points from
 * the gyroscope-based rotation sensor (no compass, so metal and magnets indoors don't throw it off),
 * where you are from counted steps. Poses arrive about 30 times a second on a background thread.
 */
class MotionPose(context: Context, private val onPose: (PhonePose) -> Unit) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val rotationSensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    /** False on phones without a rotation sensor: Locate can't work there without the camera. */
    val available get() = rotationSensor != null

    private var thread: HandlerThread? = null
    private val r = FloatArray(9)
    private var steps = StepDetector()
    private var walk = DeadReckoning()
    private var facing = floatArrayOf(0f, -1f)
    private var lastPoseMs = 0L

    fun start() {
        if (thread != null) return
        steps = StepDetector()
        walk = DeadReckoning()
        if (rotationSensor == null) {
            onPose(PhonePose(false, "This phone has no rotation sensor. Use the AR view", Vec3.ZERO, Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f)))
            return
        }
        val t = HandlerThread("motion-pose").apply { start() }
        thread = t
        val handler = Handler(t.looper)
        sm?.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME, handler)
        accelerometer?.let { sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler) }
    }

    fun stop() {
        sm?.unregisterListener(this)
        thread?.quitSafely()
        thread = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                if (steps.onSample(e.timestamp / 1_000_000, m)) walk.onStep(facing[0], facing[1])
            }

            else -> {
                SensorManager.getRotationMatrixFromVector(r, e.values)
                // Sensor world: x east-ish, y north-ish, z up. AR-style world (as LocateState expects): y up.
                // The camera looks along the phone's −z (minus the third column), the top of the phone is +y.
                val forward = Vec3(-r[2], -r[8], r[5])
                val up = Vec3(r[1], r[7], -r[4])
                val pose = PhonePose(true, null, Vec3.ZERO, forward, up)
                facing = LocateState.facingOf(pose)
                val now = SystemClock.elapsedRealtime()
                if (now - lastPoseMs < POSE_INTERVAL_MS) return
                lastPoseMs = now
                onPose(pose.copy(position = walk.phone(facing[0], facing[1])))
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val POSE_INTERVAL_MS = 33L
    }
}
