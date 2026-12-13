package app.signalvision.locate

import app.signalvision.ar.Vec3
import kotlin.math.exp

/**
 * Spots footsteps in the accelerometer's readings (the bounce of each step), so Locate can follow you
 * without the camera. Turning on the spot or holding the phone still doesn't count. No Android code.
 */
class StepDetector(
    /** How far above gravity the smoothed bounce must go to count, m/s². */
    private val highMs2: Float = 1.2f,
    /** ...and how far it must fall back before the next step can count. */
    private val lowMs2: Float = 0.3f,
    /** Nobody walks faster than about 3.5 steps a second. */
    private val minIntervalMs: Long = 280,
    private val smoothingMs: Float = 60f
) {
    private var smoothed = GRAVITY
    private var lastMs = Long.MIN_VALUE
    private var armed = true
    private var lastStepMs = Long.MIN_VALUE / 2

    /** An accelerometer reading at [timeMs]: the length of its (x, y, z) vector, m/s². True if it's a step. */
    fun onSample(timeMs: Long, magnitude: Float): Boolean {
        val dt = if (lastMs == Long.MIN_VALUE) 0f else (timeMs - lastMs).coerceIn(0, 200).toFloat()
        lastMs = timeMs
        val a = if (dt == 0f) 0f else 1f - exp(-dt / smoothingMs)
        smoothed += (magnitude - smoothed) * a
        val bounce = smoothed - GRAVITY
        if (armed && bounce > highMs2 && timeMs - lastStepMs >= minIntervalMs) {
            armed = false
            lastStepMs = timeMs
            return true
        }
        if (!armed && bounce < lowMs2) armed = true
        return false
    }

    companion object {
        const val GRAVITY = 9.81f
    }
}

/**
 * Where you are, from counted steps in the direction the phone points (you walk where you look while
 * finding something). Rougher than the camera's tracking (steps vary in length, about ±15%), but that
 * is plenty for turning on the spot and stepping aside, which is what Locate asks for.
 */
class DeadReckoning(private val stepM: Float = STEP_M) {
    private var bodyX = 0f
    private var bodyZ = 0f

    /** A step taken while facing ([fx], [fz]) (horizontal unit vector). */
    fun onStep(fx: Float, fz: Float) {
        bodyX += fx * stepM
        bodyZ += fz * stepM
    }

    /** The phone, held [ARM_M] in front of you: it circles your body as you turn, like with the camera. */
    fun phone(fx: Float, fz: Float) = Vec3(bodyX + fx * ARM_M, 0f, bodyZ + fz * ARM_M)

    companion object {
        const val STEP_M = 0.65f
        const val ARM_M = 0.3f
    }
}
