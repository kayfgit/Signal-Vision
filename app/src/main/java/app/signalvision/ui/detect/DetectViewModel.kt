package app.signalvision.ui.detect

import android.os.SystemClock
import androidx.camera.core.Camera
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.detect.Candidate
import app.signalvision.detect.Frame
import app.signalvision.detect.ScanMode
import app.signalvision.detect.Sensitivity
import app.signalvision.detect.Spot
import app.signalvision.detect.SpotDetector
import app.signalvision.detect.SpotTracker
import app.signalvision.detect.TorchClock
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Runs the IR / lens-glint scan: analyses camera frames on a background thread and drives the
 * flashlight. Frames are processed in memory and dropped; nothing is recorded or uploaded.
 */
class DetectViewModel : ViewModel() {

    /** One analysed frame, ready to draw over the preview. */
    data class Analysis(
        val candidates: List<Candidate> = emptyList(),
        val spots: List<Spot> = emptyList(),
        val bufferWidth: Int = 0,
        val bufferHeight: Int = 0,
        val rotation: Int = 0,
        val fps: Float = 0f,
        val torchOn: Boolean = false
    )

    private val _analysis = MutableStateFlow(Analysis())
    val analysis: StateFlow<Analysis> = _analysis.asStateFlow()

    private val _mode = MutableStateFlow(ScanMode.IR)
    val mode: StateFlow<ScanMode> = _mode.asStateFlow()

    private val _sensitivity = MutableStateFlow(Sensitivity.NORMAL)
    val sensitivity: StateFlow<Sensitivity> = _sensitivity.asStateFlow()

    private val _useFront = MutableStateFlow(false)
    val useFront: StateFlow<Boolean> = _useFront.asStateFlow()

    private val _showRaw = MutableStateFlow(false)
    val showRaw: StateFlow<Boolean> = _showRaw.asStateFlow()

    /** Set when a lens mode is chosen on a camera without a flashlight. */
    private val _noFlash = MutableStateFlow(false)
    val noFlash: StateFlow<Boolean> = _noFlash.asStateFlow()

    val executor: ExecutorService = Executors.newSingleThreadExecutor()
    val analyzer = ImageAnalysis.Analyzer { image -> image.use(::analyze) }

    private val detector = SpotDetector()

    // Touched only on the analyzer thread.
    private var tracker = SpotTracker(ScanMode.IR)
    private var lastFrameAt = 0L
    private var fps = 0f

    @Volatile private var resetRequested = false

    @Volatile private var torchOn = false

    @Volatile private var torchSwitchedAt = 0L

    private var camera: Camera? = null
    private var torchJob: Job? = null

    fun setMode(mode: ScanMode) {
        // Lens modes need the back camera's flashlight.
        if (mode != ScanMode.IR) _useFront.value = false
        _mode.value = mode
        resetRequested = true
        applyMode()
    }

    fun setSensitivity(sensitivity: Sensitivity) {
        _sensitivity.value = sensitivity
    }

    fun toggleRaw() {
        _showRaw.value = !_showRaw.value
    }

    fun switchCamera() {
        val front = !_useFront.value
        if (front) setMode(ScanMode.IR)
        _useFront.value = front
        resetRequested = true
    }

    /** Called after the camera is bound (or with null once it's released). */
    fun attachCamera(camera: Camera?) {
        this.camera = camera
        resetRequested = true
        applyMode()
    }

    private fun applyMode() {
        torchJob?.cancel()
        torchJob = null
        val cam = camera
        if (cam == null) {
            torchOn = false
            return
        }
        val mode = _mode.value
        val info = cam.cameraInfo
        val exposure = info.exposureState
        if (exposure.isExposureCompensationSupported) {
            // Darker picture in lens modes: only strong reflections stay bright.
            val index = if (mode == ScanMode.IR) 0 else exposure.exposureCompensationRange.lower
            runCatching { cam.cameraControl.setExposureCompensationIndex(index) }
        }
        val hasFlash = info.hasFlashUnit()
        _noFlash.value = mode != ScanMode.IR && !hasFlash
        when {
            mode == ScanMode.IR || !hasFlash -> setTorch(cam, false)

            mode == ScanMode.GLINT_STEADY -> setTorch(cam, true)

            else -> torchJob = viewModelScope.launch {
                var on = true
                while (isActive) {
                    setTorch(cam, on)
                    delay(TorchClock.BLINK_MS)
                    on = !on
                }
            }
        }
    }

    private fun setTorch(cam: Camera, on: Boolean) {
        torchOn = on
        torchSwitchedAt = SystemClock.elapsedRealtime()
        runCatching { cam.cameraControl.enableTorch(on) }
    }

    private fun analyze(image: ImageProxy) {
        val planes = image.planes
        val frame = Frame.fromYuv420(
            image.width,
            image.height,
            planes[0].buffer,
            planes[0].rowStride,
            planes[0].pixelStride,
            planes[1].buffer,
            planes[2].buffer,
            planes[1].rowStride,
            planes[1].pixelStride
        )
        val mode = _mode.value
        if (resetRequested || tracker.mode != mode) {
            tracker = SpotTracker(mode)
            resetRequested = false
        }
        detector.sensitivity = _sensitivity.value
        val now = SystemClock.elapsedRealtime()
        val torch = torchOn
        val phase = TorchClock.phase(mode, torch, now - torchSwitchedAt)
        val spots = detector.detect(frame)
        val candidates = tracker.update(spots, phase)

        if (lastFrameAt != 0L) {
            val instant = 1000f / (now - lastFrameAt).coerceAtLeast(1)
            fps = if (fps == 0f) instant else fps * 0.9f + instant * 0.1f
        }
        lastFrameAt = now
        _analysis.value = Analysis(
            candidates = candidates,
            spots = spots,
            bufferWidth = image.width,
            bufferHeight = image.height,
            rotation = image.imageInfo.rotationDegrees,
            fps = fps,
            torchOn = torch
        )
    }

    override fun onCleared() {
        torchJob?.cancel()
        executor.shutdown()
    }
}
