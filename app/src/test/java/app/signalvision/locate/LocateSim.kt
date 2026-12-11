package app.signalvision.locate

import app.signalvision.ar.FitSpec
import app.signalvision.ar.Reading
import app.signalvision.ar.SignalTrail
import app.signalvision.ar.SourceModel
import app.signalvision.ar.Vec3
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A simulated flat with a hidden transmitter, built to be harder than the locator's own model so the
 * benchmark can't flatter it:
 *  - path loss with a random exponent plus real walls (each crossed wall costs 3–6 dB);
 *  - shadowing as a smooth random field (σ 4–8 dB, correlation 1–3 m, a different kernel from the
 *    locator's);
 *  - multipath fading from a sum of plane waves (Rician near the source, Rayleigh behind walls), per
 *    channel, so it changes every few centimetres and from one Bluetooth channel to the next;
 *  - the body shadow (3–12 dB, random width) around the strongest arrival, which behind walls can be
 *    tens of degrees away from the true direction;
 *  - a lumpy phone antenna pattern, people moving (slow drift), integer dBm, a −100 dBm floor;
 *  - AR position drift (1% of distance walked);
 *  - realistic update rates: Bluetooth adverts at 3–7 Hz on random channels, the connected Wi-Fi's
 *    strength refreshed every 3 s, Wi-Fi round-trip-time ranging at 3 Hz with NLOS bias and outliers.
 */
class World(seed: Long, val radio: SimRadio) {
    // java.util.Random's first draws barely differ for neighbouring seeds: scramble the seed first.
    val rnd = Random(Sim.mix(seed))
    val width = 12.0
    val depth = 9.0
    val walls: List<DoubleArray> // x0, z0, x1, z1, loss dB
    val source: Vec3
    val p0: Double
    val exponent: Double
    val shadowSd = 4.0 + rnd.nextDouble() * 4.0
    private val shadowL = 1.0 + rnd.nextDouble() * 2.0
    private val sfK: Array<DoubleArray>
    private val sfPhase: DoubleArray
    private val angK: Array<DoubleArray>
    private val angPhase: DoubleArray
    val bodyMax = 3.0 + rnd.nextDouble() * 9.0
    val bodyShape = 0.7 + rnd.nextDouble() * 1.8
    private val antA1 = rnd.nextDouble() * 1.5
    private val antP1 = rnd.nextDouble() * 2 * PI
    private val antA2 = rnd.nextDouble() * 1.5
    private val antP2 = rnd.nextDouble() * 2 * PI
    private val channels = if (radio == SimRadio.BLUETOOTH) 3 else 1
    private val waves = 14
    private val waveDir = Array(channels) { DoubleArray(waves) { rnd.nextDouble() * 2 * PI } }
    private val wavePhase = Array(channels) { DoubleArray(waves) { rnd.nextDouble() * 2 * PI } }
    private val waveElev = Array(channels) { DoubleArray(waves) { (rnd.nextDouble() - 0.5) * 1.2 } }
    private val wavelength = 0.125
    private var drift = 0.0

    init {
        val w = ArrayList<DoubleArray>()
        // One long wall splitting the flat with a door gap, plus one or two short ones.
        val splitX = 4.0 + rnd.nextDouble() * 4.0
        val door = 1.0 + rnd.nextDouble() * (depth - 3.0)
        w += doubleArrayOf(splitX, 0.0, splitX, door, 3.0 + rnd.nextDouble() * 3)
        w += doubleArrayOf(splitX, door + 0.9, splitX, depth, 3.0 + rnd.nextDouble() * 3)
        repeat(1 + rnd.nextInt(2)) {
            val z = 2.0 + rnd.nextDouble() * (depth - 4)
            val xa = rnd.nextDouble() * width * 0.6
            w += doubleArrayOf(xa, z, xa + 2.0 + rnd.nextDouble() * 3, z, 3.0 + rnd.nextDouble() * 3)
        }
        walls = w
        source =
            Vec3(
                (0.5 + rnd.nextDouble() * (width - 1)).toFloat(),
                (0.2 + rnd.nextDouble() * 2.0).toFloat(),
                (
                    0.5 +
                        rnd.nextDouble() * (depth - 1)
                    ).toFloat()
            )
        p0 = if (radio == SimRadio.BLUETOOTH) -62.0 + rnd.nextGaussian() * 6 else -40.0 + rnd.nextGaussian() * 5
        exponent = 1.8 + rnd.nextDouble() * 1.2
        val nf = 60
        sfK = Array(nf) {
            val r = rnd.nextGaussian() / shadowL
            val t = rnd.nextDouble() * 2 * PI
            doubleArrayOf(r * cos(t), r * sin(t))
        }
        sfPhase = DoubleArray(nf) { rnd.nextDouble() * 2 * PI }
        angK = Array(nf) {
            val r = rnd.nextGaussian() / 2.0
            val t = rnd.nextDouble() * 2 * PI
            doubleArrayOf(r * cos(t), r * sin(t))
        }
        angPhase = DoubleArray(nf) { rnd.nextDouble() * 2 * PI }
    }

    fun wallsBetween(x: Double, z: Double): Double {
        var loss = 0.0
        for (w in walls) if (segmentsCross(x, z, source.x.toDouble(), source.z.toDouble(), w[0], w[1], w[2], w[3])) loss += w[4]
        return loss
    }

    private fun field(k: Array<DoubleArray>, ph: DoubleArray, x: Double, z: Double): Double {
        var s = 0.0
        for (i in k.indices) s += cos(k[i][0] * x + k[i][1] * z + ph[i])
        return s * sqrt(2.0 / k.size)
    }

    /** Strength the phone would report at [p] facing (fx, fz) on [channel], before rounding. */
    fun rssi(p: Vec3, fx: Double, fz: Double, channel: Int, dtSec: Double): Double {
        val x = p.x.toDouble()
        val z = p.z.toDouble()
        val dx = source.x - x
        val dz = source.z - z
        val dy = source.y - p.y
        val d = max(sqrt(dx * dx + dz * dz + dy * dy), 0.2)
        val wl = wallsBetween(x, z)
        val los = wl == 0.0
        var r = p0 - 10 * exponent * log10(d) - wl + shadowSd * field(sfK, sfPhase, x, z)
        // Direction the strongest energy arrives from: the true one, bent behind walls.
        val bend = (if (los) 10.0 else 35.0) * PI / 180 * field(angK, angPhase, x, z)
        val arrival = atan2(dz, dx) + bend
        val cosA = cos(atan2(fz, fx) - arrival)
        r -= bodyMax * ((1 - cosA) / 2).pow(bodyShape)
        val rel = atan2(fz, fx) - arrival
        r += antA1 * cos(rel + antP1) + antA2 * cos(2 * rel + antP2)
        // Multipath: a direct (Rician) part near the source, pure scatter (Rayleigh) behind walls.
        val kFactor = if (los) 4.0 else 0.0
        val kw = 2 * PI / wavelength * (1 + channel * 0.01)
        var re = sqrt(kFactor / (kFactor + 1))
        var im = 0.0
        val sc = sqrt(1.0 / ((kFactor + 1) * waves))
        for (i in 0 until waves) {
            val ce = cos(waveElev[channel][i])
            val phase =
                kw * (x * cos(waveDir[channel][i]) * ce + z * sin(waveDir[channel][i]) * ce + p.y * sin(waveElev[channel][i])) +
                    wavePhase[channel][i]
            re += sc * cos(phase)
            im += sc * sin(phase)
        }
        r += 10 * log10(max(re * re + im * im, 1e-4))
        // People moving about: a slow random drift.
        drift = drift * exp(-dtSec / 20.0) + rnd.nextGaussian() * sqrt(dtSec / 20.0) * 1.0
        return r + drift
    }

    /** One round-trip-time range (metres) from [p], with multipath bias and the odd outlier. */
    fun range(p: Vec3): Double {
        val d = p.distanceTo(source).toDouble()
        val nlos = wallsBetween(p.x.toDouble(), p.z.toDouble()) > 0
        val bias = if (nlos) 0.8 + 0.6 * abs(field(angK, angPhase, p.x.toDouble(), p.z.toDouble())) else 0.2
        val outlier = if (rnd.nextDouble() < 0.05) 2 + rnd.nextDouble() * 6 else 0.0
        return max(0.0, d + bias + outlier + rnd.nextGaussian() * 1.0)
    }

    fun inside(x: Double, z: Double) = x in 0.3..(width - 0.3) && z in 0.3..(depth - 0.3)

    private fun segmentsCross(ax: Double, az: Double, bx: Double, bz: Double, cx: Double, cz: Double, dx: Double, dz: Double): Boolean {
        fun orient(px: Double, pz: Double, qx: Double, qz: Double, rx: Double, rz: Double) = (qx - px) * (rz - pz) - (qz - pz) * (rx - px)
        val o1 = orient(ax, az, bx, bz, cx, cz)
        val o2 = orient(ax, az, bx, bz, dx, dz)
        val o3 = orient(cx, cz, dx, dz, ax, az)
        val o4 = orient(cx, cz, dx, dz, bx, bz)
        return o1 * o2 < 0 && o3 * o4 < 0
    }
}

enum class SimRadio(val label: String) {
    BLUETOOTH("Bluetooth tag"),
    WIFI("Wi-Fi (connected)"),
    WIFI_RTT("Wi-Fi with RTT")
}

/** How the phone knows where it is: the camera (ARCore) or the motion sensors and counted steps. */
enum class Tracking(val label: String) {
    AR("Camera (AR)"),
    MOTION("Motion sensors only")
}

/**
 * Counted steps and the rotation sensor, as the camera-free Locate uses them: each person's steps are
 * a bit longer or shorter than assumed (±12%), each step's direction wobbles (±5°), and the heading
 * slowly drifts (about 3° a minute, random walk on top). Has its own random numbers, so runs with the
 * camera are exactly as before.
 */
class MotionModel(seed: Long, startX: Double, startZ: Double) {
    private val rnd = Random(Sim.mix(seed * 17 + 3))
    private val scale = 1 + rnd.nextGaussian() * 0.12
    private val driftPerSec = rnd.nextGaussian() * 3.0 / 60 * PI / 180
    var bias = 0.0
        private set
    var x = startX
        private set
    var z = startZ
        private set
    private var walked = 0.0

    fun tick(dt: Double) {
        bias += driftPerSec * dt + rnd.nextGaussian() * sqrt(dt) * 0.002
    }

    /** The person moved [distance] metres while facing [yaw] (true). */
    fun moved(distance: Double, yaw: Double) {
        walked += distance
        while (walked >= STEP) {
            walked -= STEP
            val dir = yaw + bias + rnd.nextGaussian() * 5 * PI / 180
            x += cos(dir) * STEP * scale
            z += sin(dir) * STEP * scale
        }
    }

    private companion object {
        const val STEP = 0.65
    }
}

/** A person holding the phone at chest height, 35 cm in front of them. */
class Walker(var x: Double, var z: Double, var yaw: Double, private val rnd: Random, private val motion: MotionModel? = null) {
    val phoneHeight = 1.3
    private var driftX = 0.0
    private var driftZ = 0.0

    fun truePhone() = Vec3((x + 0.35 * cos(yaw)).toFloat(), phoneHeight.toFloat(), (z + 0.35 * sin(yaw)).toFloat())

    /** What AR tracking reports: the true position plus slowly growing drift. */
    fun reportedPhone(): Vec3 {
        motion?.let { m ->
            val f = yaw + m.bias
            return Vec3((m.x + 0.3 * cos(f)).toFloat(), phoneHeight.toFloat(), (m.z + 0.3 * sin(f)).toFloat())
        }
        val p = truePhone()
        return Vec3(p.x + driftX.toFloat(), p.y, p.z + driftZ.toFloat())
    }

    fun facing() = doubleArrayOf(cos(yaw), sin(yaw))

    /** Which way the phone thinks it faces. */
    fun reportedFacing(): DoubleArray = motion?.let { doubleArrayOf(cos(yaw + it.bias), sin(yaw + it.bias)) } ?: facing()

    /** How far the phone's idea of directions is turned from the truth, radians. */
    val headingBias get() = motion?.bias ?: 0.0

    fun walk(heading: Double, speed: Double, dt: Double, world: World) {
        turnTowards(heading, PI, dt)
        if (abs(angleDiff(heading, yaw)) < PI / 5) {
            val wobble = heading + rnd.nextGaussian() * 0.1
            val nx = x + cos(wobble) * speed * dt
            val nz = z + sin(wobble) * speed * dt
            if (world.inside(nx, nz)) {
                val step = hypot(nx - x, nz - z)
                driftX += rnd.nextGaussian() * 0.01 * sqrt(step) * 0.3
                driftZ += rnd.nextGaussian() * 0.01 * sqrt(step) * 0.3
                motion?.moved(step, yaw)
                x = nx
                z = nz
            }
        }
    }

    fun tick(dt: Double) {
        motion?.tick(dt)
    }

    fun turnTowards(heading: Double, rate: Double, dt: Double) {
        val d = angleDiff(heading, yaw)
        yaw += d.coerceIn(-rate * dt, rate * dt)
    }

    companion object {
        fun angleDiff(a: Double, b: Double): Double {
            var d = (a - b) % (2 * PI)
            if (d > PI) d -= 2 * PI
            if (d < -PI) d += 2 * PI
            return d
        }
    }
}

/** Errors at one moment of a run. Missing estimates count as a random guess. */
data class Snapshot(
    val positionErr: Double,
    val bearingErrDeg: Double,
    val userDistance: Double,
    val hasEstimate: Boolean,
    val crbM: Double = Double.NaN,
    /** New locator only: was the truth inside the shown 68% arc, and inside the 68% distance range? */
    val inArc: Boolean? = null,
    val inRange: Boolean? = null,
    /** Whatever the run's probe measured from the estimate (see [Sim.run]). */
    val probe: Any? = null
)

/** The search strategy: what the person does and how the estimate is made. */
enum class Method(val label: String) {
    OLD("Before: AR dots + old fit"),
    NEW("After: guided search + new locator"),
    OLD_FIT_NEW_WALK("Old fit, guided walk"),
    NEW_FIT_OLD_WALK("New locator, old walk")
}

object Sim {
    /** Guide thresholds to try, from LOCATE_TUNING="minSpinSeconds=8,asideSpreadDeg=60" (benchmarking only). */
    val tuning: GuideTuning = System.getenv("LOCATE_TUNING")?.takeIf { it.isNotBlank() }?.let { env ->
        var t = GuideTuning()
        for (kv in env.split(',')) {
            val (k, v) = kv.split('=').map { it.trim() }
            t = when (k) {
                "minSpinSeconds" -> t.copy(minSpinSeconds = v.toFloat())
                "perSectorFast" -> t.copy(perSectorFast = v.toInt())
                "asideM" -> t.copy(asideM = v.toFloat())
                "asideSpreadDeg" -> t.copy(asideSpreadDeg = v.toFloat())
                "keepWalkingSpreadDeg" -> t.copy(keepWalkingSpreadDeg = v.toFloat())
                "keepWalkingSidewaysM" -> t.copy(keepWalkingSidewaysM = v.toFloat())
                "legFactor" -> t.copy(legFactor = v.toFloat())
                "legMinM" -> t.copy(legMinM = v.toFloat())
                "legMaxM" -> t.copy(legMaxM = v.toFloat())
                "coarseBelowPerSec" -> t.copy(coarseBelowPerSec = v.toFloat())
                "walkBelowPerSec" -> t.copy(walkBelowPerSec = v.toFloat())
                "slowAsideM" -> t.copy(slowAsideM = v.toFloat())
                else -> error("unknown tuning $k")
            }
        }
        t
    } ?: GuideTuning()

    val CHECKPOINTS = intArrayOf(15, 30, 60, 90)
    private const val DT = 0.05

    fun mix(seed: Long): Long {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun spec(radio: SimRadio): LocatorSpec {
        var s = if (radio == SimRadio.BLUETOOTH) LocatorSpec.BLUETOOTH else LocatorSpec.WIFI
        // Model settings to try, from LOCATE_SPEC="nearbyPriorM=4,shadowSd=5" (benchmarking only).
        System.getenv("LOCATE_SPEC")?.takeIf { it.isNotBlank() }?.split(',')?.forEach { kv ->
            val (k, v) = kv.split('=').map { it.trim() }
            val d = v.toDouble()
            s = when (k) {
                "nearbyPriorM" -> s.copy(nearbyPriorM = d)
                "shadowSd" -> s.copy(shadowSd = d)
                "shadowCorrM" -> s.copy(shadowCorrM = d)
                "bodyMean" -> s.copy(bodyMean = d)
                "bodySd" -> s.copy(bodySd = d)
                "marginM" -> s.copy(marginM = d)
                "modelSd" -> s.copy(modelSd = d)
                "fadingSd" -> s.copy(fadingSd = d)
                else -> error("unknown spec $k")
            }
        }
        return s
    }

    /**
     * Runs one search for [seconds]; returns a snapshot at each of [CHECKPOINTS]. [probe] (new locator only) gets the
     * estimate, the true source and the true phone position at each checkpoint; what it returns goes in the snapshot.
     */
    fun run(
        seed: Long,
        radio: SimRadio,
        method: Method,
        withCrb: Boolean = false,
        tracking: Tracking = Tracking.AR,
        probe: ((LocateEstimate?, Vec3, Vec3) -> Any?)? = null
    ): List<Snapshot> {
        val world = World(seed, radio)
        val rnd = Random(mix(seed * 31 + 7))
        // Start at least 3 m from the source, facing anywhere.
        var sx: Double
        var sz: Double
        do {
            sx = 0.5 + rnd.nextDouble() * (world.width - 1)
            sz = 0.5 + rnd.nextDouble() * (world.depth - 1)
        } while (hypot(sx - world.source.x, sz - world.source.z) < 3.0)
        val startYaw = rnd.nextDouble() * 2 * PI
        val walker = Walker(sx, sz, startYaw, rnd, if (tracking == Tracking.MOTION) MotionModel(seed, sx, sz) else null)
        val startPhone = walker.truePhone()

        val guidedWalk = method == Method.NEW || method == Method.OLD_FIT_NEW_WALK
        val newFit = method == Method.NEW || method == Method.NEW_FIT_OLD_WALK
        val spec = spec(radio)
        val locator = Locator(spec)
        val trail = SignalTrail()
        val rate = when (radio) {
            SimRadio.BLUETOOTH -> 3.0 + rnd.nextDouble() * 4.0
            SimRadio.WIFI -> 1.0
            SimRadio.WIFI_RTT -> 3.0
        }
        val guide = Guide(if (radio == SimRadio.WIFI) 1f / 3f else rate.toFloat(), tuning = tuning)
        var nextReading = rnd.nextDouble() / rate
        var wifiValue = Double.NaN
        var wifiRefresh = 0.0

        var estimate: LocateEstimate? = null
        var oldFitPos: Vec3? = null
        var waypoint: DoubleArray? = null
        var turnDir = if (rnd.nextBoolean()) 1.0 else -1.0
        val out = ArrayList<Snapshot>()
        var t = 0.0
        var nextEstimate = 1.0
        var ci = 0
        while (ci < CHECKPOINTS.size) {
            t += DT
            walker.tick(DT)
            val phoneTrue = walker.truePhone()
            val phone = walker.reportedPhone()
            val f = walker.facing()
            val fr = walker.reportedFacing()

            // Readings.
            while (t >= nextReading) {
                val r: Double? = when (radio) {
                    SimRadio.BLUETOOTH -> world.rssi(phoneTrue, f[0], f[1], rnd.nextInt(3), 1 / rate)

                    SimRadio.WIFI -> {
                        if (t >= wifiRefresh || wifiValue.isNaN()) {
                            wifiValue = world.rssi(phoneTrue, f[0], f[1], 0, 3.0)
                            wifiRefresh = t + 3.0
                        }
                        wifiValue
                    }

                    SimRadio.WIFI_RTT -> world.rssi(phoneTrue, f[0], f[1], 0, 1 / rate)
                }
                val q = r?.roundToInt()
                if (q != null && q > -100) {
                    val ms = (t * 1000).toLong()
                    if (locator.add(
                            Sample(phone, fr[0].toFloat(), fr[1].toFloat(), q, ms)
                        )
                    ) {
                        guide.onReading(phone, fr[0].toFloat(), fr[1].toFloat(), ms)
                    }
                    trail.add(phone, phone, q, ms)
                }
                if (radio == SimRadio.WIFI_RTT) {
                    locator.addRange(RangeSample(phone, world.range(phoneTrue).toFloat(), 1f, (t * 1000).toLong()))
                }
                nextReading += when (radio) {
                    SimRadio.BLUETOOTH -> -ln(1 - rnd.nextDouble()) / rate
                    else -> 1 / rate
                }
            }

            // Estimates, once a second.
            if (t >= nextEstimate) {
                nextEstimate += 1.0
                if (newFit || guidedWalk) estimate = locator.estimate(phone)
                if (!newFit || !guidedWalk) {
                    val readings = trail.orbs().map { Reading(it.measuredAt, it.rssi) }
                    oldFitPos = SourceModel.fit(readings, FitSpec.INDOOR)?.position
                }
            }

            // The person.
            if (guidedWalk) {
                // The guide always works from the new locator (that's what drives it on screen).
                val ins = guide.update(phone, (t * 1000).toLong(), estimate)
                when (ins.move) {
                    Move.SPIN -> walker.yaw += turnDir * ins.turnDegPerSec * PI / 180 * DT * (0.85 + 0.3 * rnd.nextDouble())

                    Move.STEP_ASIDE, Move.WALK -> {
                        val h = ins.heading!!
                        // The arrow on screen is drawn in the phone's idea of directions.
                        walker.walk(atan2(h.z.toDouble(), h.x.toDouble()) - walker.headingBias + rnd.nextGaussian() * 0.05, 0.7, DT, world)
                    }

                    Move.FOUND -> walker.yaw += 0.2 * DT
                }
                if (ins.move != Move.SPIN && rnd.nextDouble() < 0.002) turnDir = -turnDir
            } else {
                // Before: walk around between random spots looking at the AR dots, then follow the old
                // arrow once there is one, and explore again on reaching where it pointed.
                val target = oldFitPos?.let { doubleArrayOf(it.x.toDouble(), it.z.toDouble()) }
                    ?.takeIf { hypot(it[0] - walker.x, it[1] - walker.z) > 0.6 }
                if (target == null && (waypoint == null || hypot(waypoint[0] - walker.x, waypoint[1] - walker.z) < 0.4)) {
                    waypoint = doubleArrayOf(0.5 + rnd.nextDouble() * (world.width - 1), 0.5 + rnd.nextDouble() * (world.depth - 1))
                }
                val goal = target ?: waypoint!!
                walker.walk(atan2(goal[1] - walker.z, goal[0] - walker.x), 0.7, DT, world)
            }

            if (t >= CHECKPOINTS[ci] - 1e-9) {
                val user = walker.reportedPhone()
                val trueUser = walker.truePhone()
                val src = world.source
                val userDist = hypot((src.x - trueUser.x).toDouble(), (src.z - trueUser.z).toDouble())
                val trueBearing = atan2((src.z - trueUser.z).toDouble(), (src.x - trueUser.x).toDouble())
                // The arrow is judged from where the search started (always 3 m or more from the source),
                // so arriving early doesn't leave a handful of hard cases to judge it on.
                val startBearing = atan2(src.z - startPhone.z, src.x - startPhone.x).toDouble()
                val estPos: Vec3?
                val estBearing: Double?
                var inArc: Boolean? = null
                var inRange: Boolean? = null
                var probed: Any? = null
                if (newFit) {
                    val e = locator.estimate(user)
                    probed = probe?.invoke(e, src, trueUser)
                    if (e != null && userDist >= 1.5) {
                        val b = atan2(e.direction.z.toDouble(), e.direction.x.toDouble()) - walker.headingBias
                        inArc = abs(Walker.angleDiff(b, trueBearing)) * 180 / PI <= e.spreadDeg
                        inRange = userDist in e.distanceLowM..e.distanceHighM
                    }
                    estPos = e?.position
                    estBearing =
                        locator.estimate(startPhone)?.let {
                            atan2(it.direction.z.toDouble(), it.direction.x.toDouble()) - walker.headingBias
                        }
                } else {
                    estPos = oldFitPos
                    estBearing = oldFitPos?.let { atan2((it.z - startPhone.z).toDouble(), (it.x - startPhone.x).toDouble()) }
                }
                val crb = if (withCrb) Crb.positionBound(locator.samples(), locator.rangeSamples(), world.source, spec) else Double.NaN
                out += if (estPos == null || estBearing == null) {
                    Snapshot(userDist, 90.0, userDist, false, crb, probe = probed)
                } else {
                    Snapshot(
                        hypot((estPos.x - src.x).toDouble(), (estPos.z - src.z).toDouble()),
                        abs(Walker.angleDiff(estBearing, startBearing)) * 180 / PI,
                        userDist,
                        true,
                        crb,
                        inArc,
                        inRange,
                        probed
                    )
                }
                ci++
            }
        }
        return out
    }
}

/**
 * The Cramér–Rao bound: no unbiased estimator can beat it with the same readings, whatever its cleverness.
 * Computed for the locator's own measurement model (shadowing correlated between spots, unknown strength,
 * path-loss exponent and body loss, with the same priors), at the true source position.
 */
object Crb {
    fun positionBound(samples: List<Sample>, ranges: List<RangeSample>, source: Vec3, spec: LocatorSpec): Double {
        val bins = LocatorMath.bins(samples, spec)
        val rbins = LocatorMath.rangeBins(ranges, spec)
        if (bins.size < 3 && rbins.isEmpty()) return Double.NaN
        val m = bins.size
        val sx = source.x.toDouble()
        val sy = source.y.toDouble()
        val sz = source.z.toDouble()
        val k = 10 * spec.exponentMean / ln(10.0)
        val b = spec.bodyMean
        // Parameters: x, z, P0, k, B. Jacobian of each group's mean strength.
        val j = Array(m) { DoubleArray(5) }
        for (i in 0 until m) {
            val bn = bins[i]
            val dx = sx - bn.x
            val dz = sz - bn.z
            val dy = sy - bn.y
            val hd = max(hypot(dx, dz), 1e-3)
            val d2 = max(hd * hd + dy * dy, 0.09)
            val c = (dx * bn.fx + dz * bn.fz) / hd
            val h = LocatorMath.body(c, spec.bodyShape)
            // d(cos α)/dx and /dz for α between facing and the direction to the source.
            val dcdx = bn.fx / hd - c * dx / (hd * hd)
            val dcdz = bn.fz / hd - c * dz / (hd * hd)
            val base = ((1 - c) / 2).coerceIn(1e-6, 1.0)
            val dh = -spec.bodyShape / 2 * base.pow(spec.bodyShape - 1)
            j[i][0] = -k * dx / d2 - b * dh * dcdx
            j[i][1] = -k * dz / d2 - b * dh * dcdz
            j[i][2] = 1.0
            j[i][3] = -0.5 * ln(d2)
            j[i][4] = -h
        }
        val prep = LocatorMath.Prepared(bins, emptyList(), spec)
        val fim = Array(5) { DoubleArray(5) }
        if (m > 0) {
            val wcols = Array(5) { col -> DoubleArray(m).also { LocatorMath.forward(prep.chol, m, DoubleArray(m) { j[it][col] }, it) } }
            for (a in 0 until 5) for (c in 0 until 5) fim[a][c] = LocatorMath.dot(wcols[a], wcols[c])
        }
        for (r in rbins) {
            val dx = sx - r.x
            val dz = sz - r.z
            val d = max(sqrt(dx * dx + dz * dz + (sy - r.y).pow(2)), 1e-3)
            val g = doubleArrayOf(dx / d, dz / d)
            // Student-t with ν = 4 carries (ν+1)/(ν+3) of a Gaussian's information.
            val info = 5.0 / 7.0 / (r.sd * r.sd)
            for (a in 0..1) for (c in 0..1) fim[a][c] += info * g[a] * g[c]
        }
        fim[2][2] += prep.prec[0]
        fim[3][3] += prep.prec[1]
        fim[4][4] += prep.prec[2]
        val inv = invert(fim) ?: return Double.NaN
        return sqrt(max(inv[0][0] + inv[1][1], 0.0))
    }

    private fun invert(a: Array<DoubleArray>): Array<DoubleArray>? {
        val n = a.size
        val m = Array(n) { i ->
            DoubleArray(2 * n) { c ->
                if (c < n) {
                    a[i][c]
                } else if (c - n == i) {
                    1.0
                } else {
                    0.0
                }
            }
        }
        for (col in 0 until n) {
            val piv = (col until n).maxBy { abs(m[it][col]) }
            if (abs(m[piv][col]) < 1e-12) return null
            val tmp = m[col]
            m[col] = m[piv]
            m[piv] = tmp
            val p = m[col][col]
            for (c in 0 until 2 * n) m[col][c] /= p
            for (r in 0 until n) {
                if (r != col) {
                    val f = m[r][col]
                    if (f != 0.0) for (c in 0 until 2 * n) m[r][c] -= f * m[col][c]
                }
            }
        }
        return Array(n) { i -> DoubleArray(n) { c -> m[i][c + n] } }
    }
}

object Stats {
    fun median(xs: List<Double>) = quantile(xs, 0.5)

    fun quantile(xs: List<Double>, q: Double): Double {
        val s = xs.filter { !it.isNaN() }.sorted()
        if (s.isEmpty()) return Double.NaN
        val pos = q * (s.size - 1)
        val lo = pos.toInt()
        val hi = min(lo + 1, s.size - 1)
        return s[lo] + (s[hi] - s[lo]) * (pos - lo)
    }
}
