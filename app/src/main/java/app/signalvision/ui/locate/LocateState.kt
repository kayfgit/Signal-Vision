package app.signalvision.ui.locate

import app.signalvision.ar.Vec3
import app.signalvision.data.RttRanger
import app.signalvision.locate.Guide
import app.signalvision.locate.Instruction
import app.signalvision.locate.LocateEstimate
import app.signalvision.locate.Locator
import app.signalvision.locate.LocatorSpec
import app.signalvision.locate.Move
import app.signalvision.locate.RangeSample
import app.signalvision.locate.Sample
import app.signalvision.signals.RssiSample
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.ui.ar.ArFrame
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Everything the Locate screen draws, refreshed every AR frame. */
data class LocateUi(
    val tracking: Boolean = false,
    val hint: String? = "Starting…",
    val hasTarget: Boolean = false,
    val instruction: Instruction = Instruction(Move.SPIN, sectorsDone = List(8) { false }),
    /**
     * Where the arrow points, degrees clockwise from straight ahead (the camera's direction), or null
     * when there's nothing to point at yet.
     */
    val arrowDeg: Float? = null,
    /** Half-width of the confidence wedge around the arrow, degrees. */
    val spreadDeg: Float = 180f,
    val distanceM: Float? = null,
    val distanceLowM: Float? = null,
    val distanceHighM: Float? = null,
    /** For the turn ring: the camera's facing, degrees clockwise in the AR world. */
    val facingDeg: Float = 0f,
    val live: RssiSample? = null,
    val readings: Int = 0,
    val rtt: RttRanger.Status = RttRanger.Status.OFF,
    val ranges: Int = 0,
    /** Fewer than one reading a second (ordinary Wi-Fi): the guide zig-zags instead of turning. */
    val slow: Boolean = false,
    /** How strongly the AR glow shows (see [app.signalvision.locate.Heat.sure]): low while still unsure. */
    val glowSure: Float = 1f
)

/**
 * Where the phone is and which way it points: from ARCore in the AR view, from the motion sensors
 * (turns and counted steps) in Locate. Positions in metres; y is up.
 */
data class PhonePose(val tracking: Boolean, val hint: String?, val position: Vec3, val forward: Vec3, val up: Vec3) {
    companion object {
        fun of(f: ArFrame) = PhonePose(f.tracking, f.hint, f.position, f.forward, f.up)
    }
}

/**
 * Glue between phone poses, the tracked signal's readings and the locator. On the pose thread each pose
 * files the latest reading under the phone's position and facing; about once a second the locator runs
 * in the background; the guide turns the result into the next step; the arrow is turned to the camera.
 */
class LocateState(private val latest: (String) -> RssiSample?, private val rtt: RttRanger?) {
    private val _ui = MutableStateFlow(LocateUi())
    val ui: StateFlow<LocateUi> = _ui.asStateFlow()

    @Volatile private var target: SignalSource? = null

    @Volatile private var locator = Locator(LocatorSpec.BLUETOOTH)

    @Volatile private var guide = Guide(EXPECTED_BLE_PER_SEC)

    @Volatile private var estimate: LocateEstimate? = null
    private val pendingRanges = ConcurrentLinkedQueue<RttRanger.Range>()

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "locate").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }
    private val busy = AtomicBoolean(false)
    private val generation = AtomicInteger()

    // Pose thread only.
    private var lastSampleMs = Long.MIN_VALUE
    private var lastEstimateMs = 0L

    /** Starts over for [source] (or nothing). */
    fun setTarget(source: SignalSource?) {
        if (source?.id == target?.id) return
        target = source
        reset()
    }

    /** The locator's latest belief (for the AR view's glow and marker). */
    fun estimate(): LocateEstimate? = estimate

    /** A new AR session or pose source: positions from the old one mean nothing now. */
    fun reset() {
        generation.incrementAndGet()
        val s = target
        val wifi = s?.kind == SignalKind.WIFI
        locator = Locator(if (wifi) LocatorSpec.WIFI else LocatorSpec.BLUETOOTH)
        guide = Guide(if (wifi) EXPECTED_WIFI_PER_SEC else EXPECTED_BLE_PER_SEC)
        estimate = null
        pendingRanges.clear()
        lastSampleMs = Long.MIN_VALUE
        rtt?.stop()
        if (s != null && wifi) rtt?.start(s.address) { pendingRanges.add(it) }
    }

    fun close() {
        rtt?.close()
        worker.shutdownNow()
    }

    fun onFrame(f: ArFrame) = onPose(PhonePose.of(f))

    fun onPose(f: PhonePose) {
        val s = target
        val sample = s?.let { latest(it.id) }
        if (!f.tracking) {
            _ui.value = _ui.value.copy(tracking = false, hint = f.hint, live = sample, hasTarget = s != null)
            return
        }
        val facing = facingOf(f)
        val loc = locator
        val g = guide
        if (sample != null && sample.timeMs > lastSampleMs) {
            lastSampleMs = sample.timeMs
            if (loc.add(Sample(f.position, facing[0], facing[1], sample.rssi, sample.timeMs))) {
                g.onReading(f.position, facing[0], facing[1], sample.timeMs)
            }
        }
        // Round-trip-time answers: a distance and a fresh strength each, filed where the phone is now.
        while (true) {
            val r = pendingRanges.poll() ?: break
            loc.addRange(RangeSample(f.position, r.distanceM, r.sdM, r.timeMs))
            if (loc.add(Sample(f.position, facing[0], facing[1], r.rssi, r.timeMs))) g.onReading(f.position, facing[0], facing[1], r.timeMs)
        }

        val now = System.currentTimeMillis()
        if (now - lastEstimateMs >= ESTIMATE_INTERVAL_MS && busy.compareAndSet(false, true)) {
            lastEstimateMs = now
            val from = f.position
            val gen = generation.get()
            try {
                worker.execute {
                    try {
                        val e = loc.estimate(from)
                        if (gen == generation.get()) estimate = e
                    } finally {
                        busy.set(false)
                    }
                }
            } catch (_: RejectedExecutionException) {
                busy.set(false)
            }
        }

        val e = estimate
        val ins = g.update(f.position, android.os.SystemClock.elapsedRealtime(), e)
        val pointTo: Vec3? = when (ins.move) {
            Move.STEP_ASIDE, Move.WALK -> ins.heading
            else -> e?.direction
        }
        val facingDeg = Math.toDegrees(atan2(facing[1], facing[0]).toDouble()).toFloat()
        _ui.value = LocateUi(
            tracking = true,
            hint = null,
            hasTarget = s != null,
            instruction = ins,
            arrowDeg = pointTo?.let { -Math.toDegrees(Guide.relativeAngle(facing[0], facing[1], it).toDouble()).toFloat() },
            spreadDeg = e?.spreadDeg ?: 180f,
            distanceM = e?.distanceM,
            distanceLowM = e?.distanceLowM,
            distanceHighM = e?.distanceHighM,
            glowSure = e?.heat?.sure ?: 0f,
            facingDeg = facingDeg,
            live = sample,
            readings = loc.readings(),
            rtt = rtt?.status ?: RttRanger.Status.OFF,
            ranges = loc.rangeCount(),
            slow = g.readingsPerSec < 1f
        )
    }

    companion object {
        const val ESTIMATE_INTERVAL_MS = 1000L
        const val EXPECTED_BLE_PER_SEC = 4f
        const val EXPECTED_WIFI_PER_SEC = 1f / 3f

        /**
         * Which way the phone faces, horizontally: where the camera points, or where the top of the phone
         * points when it's held flat (camera looking at the floor).
         */
        fun facingOf(f: PhonePose): FloatArray {
            val fl = hypot(f.forward.x, f.forward.z)
            if (fl > 0.4f) return floatArrayOf(f.forward.x / fl, f.forward.z / fl)
            val ul = hypot(f.up.x, f.up.z).takeIf { it > 1e-4f } ?: return floatArrayOf(0f, -1f)
            return floatArrayOf(f.up.x / ul, f.up.z / ul)
        }
    }
}
