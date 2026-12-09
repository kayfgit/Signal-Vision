package app.signalvision.extras

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/** Microphone → [UltrasoundFrame]s, while collected. Audio stays in memory and is dropped after each block. */
object UltrasoundMonitor {
    const val SAMPLE_RATE = 48_000
    const val BLOCK = 4096

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Raw audio without the voice filters, where the phone offers it: they can cut high frequencies. */
    private fun source(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java)
        return if (am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
            MediaRecorder.AudioSource.UNPROCESSED
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
    }

    @SuppressLint("MissingPermission") // checked by the caller with hasPermission()
    fun frames(context: Context): Flow<UltrasoundFrame> = flow {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            source(context),
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(
                min,
                BLOCK * 4
            )
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            error("The microphone couldn't be opened (another app may be using it).")
        }
        val detector = UltrasoundDetector(SAMPLE_RATE, BLOCK)
        val pcm = ShortArray(BLOCK)
        val block = FloatArray(BLOCK)
        try {
            rec.startRecording()
            while (coroutineContext.isActive) {
                var got = 0
                while (got < BLOCK) {
                    val n = rec.read(pcm, got, BLOCK - got)
                    if (n <= 0) error("The microphone stopped delivering audio.")
                    got += n
                }
                for (i in 0 until BLOCK) block[i] = pcm[i] / 32768f
                emit(detector.process(block, System.currentTimeMillis()))
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }.flowOn(Dispatchers.IO)
}

/** Magnetometer → [MagnetReading]s, while collected. */
object MagnetMonitor {
    fun available(context: Context) =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null

    fun readings(context: Context, tracker: MagnetTracker): Flow<MagnetReading> = callbackFlow {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (sm == null || sensor == null) {
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                trySend(tracker.update(e.values[0], e.values[1], e.values[2]))
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sm.unregisterListener(listener) }
    }
}

/** Whether this phone has ultra-wideband hardware. */
object UwbSupport {
    fun has(context: Context) = context.packageManager.hasSystemFeature("android.hardware.uwb")
}
