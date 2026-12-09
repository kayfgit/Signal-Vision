package app.signalvision.data

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Which way the phone points, from its rotation sensor (compass + gyro), in degrees clockwise from north. */
object Compass {

    /**
     * Heading of where the back camera looks, from a 3×3 row-major rotation matrix (device → world:
     * x east, y north, z up). When the phone lies flat and the camera looks at the floor, the top edge of
     * the phone is used instead.
     */
    fun azimuthOf(r: FloatArray): Float {
        // The camera looks along the device's −z axis; its world direction is −(third column).
        var east = -r[2]
        var north = -r[5]
        if (hypot(east, north) < 0.5f) {
            east = r[1] // the device's +y axis (top edge)
            north = r[4]
        }
        return normalize(Math.toDegrees(atan2(east, north).toDouble()).toFloat())
    }

    fun normalize(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    /**
     * Headings as the phone turns (true north when [lat]/[lon] are given, otherwise magnetic north), or
     * nothing on phones without a rotation sensor.
     */
    fun headings(context: Context, lat: Double? = null, lon: Double? = null): Flow<Float> = callbackFlow {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensor == null) {
            close()
            return@callbackFlow
        }
        val declination = if (lat != null && lon != null) {
            GeomagneticField(lat.toFloat(), lon.toFloat(), 0f, System.currentTimeMillis()).declination
        } else {
            0f
        }
        val r = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(r, e.values)
                trySend(normalize(azimuthOf(r) + declination))
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sm.unregisterListener(listener) }
    }
}
