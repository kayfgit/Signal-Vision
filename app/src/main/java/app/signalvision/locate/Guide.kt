package app.signalvision.locate

import app.signalvision.ar.Vec3
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/** What to do next to narrow down the source. */
enum class Move {
    /** Turn slowly on the spot: your body blocks the signal when it's behind you, which shows the direction. */
    SPIN,

    /** Walk a couple of metres sideways, so the next turn looks from a new angle (finds the distance). */
    STEP_ASIDE,

    /** Walk the way the arrow points. */
    WALK,

    /** It's within about a metre. */
    FOUND
}

data class Instruction(
    val move: Move,
    /** For [Move.STEP_ASIDE] and [Move.WALK]: which way to go (horizontal unit vector, AR world). */
    val heading: Vec3? = null,
    /** For [Move.SPIN]: which facing directions already have enough readings. */
    val sectorsDone: List<Boolean> = emptyList(),
    /** For [Move.STEP_ASIDE] and [Move.WALK]: metres left on this leg. */
    val metresLeft: Float = 0f,
    /** For [Move.SPIN]: how fast to turn so each direction gets its readings. */
    val turnDegPerSec: Float = 30f
)

/** The guide's thresholds; the defaults are what the simulated benchmark found works best. */
data class GuideTuning(
    val minSpinSeconds: Float = 8f,
    val perSectorFast: Int = 1,
    val asideM: Float = 2.5f,
    val asideSpreadDeg: Float = 70f,
    val keepWalkingSpreadDeg: Float = 40f,
    val keepWalkingSidewaysM: Float = 2f,
    /** Below this many readings a second, a turn only needs a reading every quarter turn. */
    val coarseBelowPerSec: Float = 1f,
    /**
     * Below this many readings a second, don't turn on the spot at all: a turn would take half a
     * minute. Zig-zag instead, which collects readings in new places and facing new ways at once.
     */
    val walkBelowPerSec: Float = 1f,
    /** Zig-zag leg length for slow signals: long, so the readings span the room. */
    val slowAsideM: Float = 2.5f,
    val legFactor: Float = 0.6f,
    val legMinM: Float = 1.5f,
    val legMaxM: Float = 4f
)

/**
 * Turns the locator's uncertainty into the next physical step, the active part of the search.
 *
 * A turn on the spot measures the body shadow in every direction (the bearing); stepping aside and
 * turning again triangulates; walking along the arrow shrinks the distance, which makes every reading
 * more telling (strength changes fastest close to the source). [readingsPerSec] sets how slowly to turn.
 */
class Guide(expectedPerSec: Float, private val sectors: Int = 8, private val tuning: GuideTuning = GuideTuning()) {
    private val recent = ArrayDeque<Long>()
    private var firstReadingMs = Long.MIN_VALUE
    private var rate = expectedPerSec

    /** Readings actually arriving per second (the last 15 s), or the expected rate until there are some. */
    val readingsPerSec: Float get() = rate
    private val perSector get() = if (rate >= 2f) tuning.perSectorFast else 1

    /** Facing directions grouped for a turn: slow signals can't give a reading every eighth of a turn. */
    private val group get() = if (rate < tuning.coarseBelowPerSec) 2 else 1
    private val spinSeconds get() = max(tuning.minSpinSeconds, sectors / group * perSector / max(rate, 0.05f) * 1.25f).coerceAtMost(60f)
    val turnDegPerSec get() = 360f / spinSeconds

    private var move = Move.SPIN
    private var spinCenter: Vec3? = null
    private var spinStartMs = 0L
    private val counts = IntArray(sectors)
    private var legStart: Vec3? = null
    private var legDir: Vec3? = null
    private var legLength = 0f
    private var lastProgressMs = 0L
    private var lastProgressPos: Vec3? = null
    private var asideSign = 1f

    val current: Move get() = move

    /** Every reading, so a turn knows which directions are covered. */
    fun onReading(position: Vec3, facingX: Float, facingZ: Float, timeMs: Long) {
        if (firstReadingMs == Long.MIN_VALUE) firstReadingMs = timeMs
        recent.addLast(timeMs)
        while (recent.first() < timeMs - RATE_WINDOW_MS) recent.removeFirst()
        val span = (timeMs - max(firstReadingMs, timeMs - RATE_WINDOW_MS)).coerceAtLeast(3000L)
        if (timeMs - firstReadingMs >= 3000L) rate = recent.size * 1000f / span
        if (move != Move.SPIN) return
        val c = spinCenter ?: return
        if (hypot(position.x - c.x, position.z - c.z) > SPIN_RADIUS_M) return
        counts[LocatorMath.sectorOf(facingX.toDouble(), facingZ.toDouble(), sectors)]++
    }

    fun update(position: Vec3, nowMs: Long, estimate: LocateEstimate?): Instruction {
        when (move) {
            Move.SPIN -> if (slow) {
                explore(position, nowMs, estimate)
            } else {
                val c = spinCenter
                if (c == null || hypot(position.x - c.x, position.z - c.z) > SPIN_RADIUS_M * 2) startSpin(position, nowMs)
                val groups = groupsDone()
                val done = groups.count { it }
                val elapsed = (nowMs - spinStartMs) / 1000f
                if (done == groups.size || (done >= groups.size - 1 && elapsed > spinSeconds * 1.5f) || elapsed > spinSeconds * 3f) {
                    afterSpin(position, nowMs, estimate)
                }
            }

            Move.STEP_ASIDE, Move.WALK -> {
                if (estimate != null && isFound(estimate)) {
                    found()
                } else {
                    if (move == Move.WALK && estimate != null) legDir = estimate.direction
                    val start = legStart ?: position
                    val walked = hypot(position.x - start.x, position.z - start.z)
                    val lp = lastProgressPos
                    if (lp == null || hypot(position.x - lp.x, position.z - lp.z) > 0.3f) {
                        lastProgressPos = position
                        lastProgressMs = nowMs
                    }
                    val stuck = nowMs - lastProgressMs > STUCK_MS
                    if (walked >= legLength || stuck) afterLeg(position, nowMs, estimate)
                }
            }

            Move.FOUND -> {
                // Newer readings say it's further: carry on (with some slack, so it doesn't flicker).
                if (estimate != null && estimate.withinOneMetre < 0.3f && estimate.distanceM > LOST_M) {
                    startLeg(Move.WALK, estimate.direction, legFor(estimate), position, nowMs)
                }
            }
        }
        return instruction(position)
    }

    private fun groupsDone(): List<Boolean> {
        val g = group
        return (0 until sectors / g).map { i -> (0 until g).sumOf { counts[i * g + it] } >= perSector }
    }

    private fun isFound(e: LocateEstimate) = e.withinOneMetre > 0.6f || (e.distanceHighM < 1.2f && e.spreadDeg < 90f)

    /** Sure enough of the way to keep walking: a narrow arc, or a sideways error of about a metre. */
    private fun sureOfWay(e: LocateEstimate) =
        e.spreadDeg < tuning.keepWalkingSpreadDeg || Math.toRadians(e.spreadDeg.toDouble()) * e.distanceM < tuning.keepWalkingSidewaysM

    private fun found() {
        move = Move.FOUND
    }

    private fun startSpin(position: Vec3, nowMs: Long) {
        move = Move.SPIN
        spinCenter = position
        spinStartMs = nowMs
        counts.fill(0)
    }

    private fun startLeg(m: Move, dir: Vec3, length: Float, position: Vec3, nowMs: Long) {
        move = m
        legDir = dir
        legLength = length
        legStart = position
        lastProgressPos = position
        lastProgressMs = nowMs
    }

    private fun legFor(e: LocateEstimate) = (e.distanceM * tuning.legFactor).coerceIn(tuning.legMinM, tuning.legMaxM)

    private fun afterSpin(position: Vec3, nowMs: Long, e: LocateEstimate?) {
        when {
            e == null -> startLeg(Move.STEP_ASIDE, Vec3(1f, 0f, 0f), tuning.asideM, position, nowMs)
            isFound(e) -> found()
            e.spreadDeg > tuning.asideSpreadDeg -> aside(e, position, nowMs)
            else -> startLeg(Move.WALK, e.direction, legFor(e), position, nowMs)
        }
    }

    private fun afterLeg(position: Vec3, nowMs: Long, e: LocateEstimate?) {
        when {
            e == null -> turnOrExplore(position, nowMs, null)

            isFound(e) -> found()

            // Still sure of the way: keep going without stopping to turn.
            move == Move.WALK && sureOfWay(e) -> startLeg(Move.WALK, e.direction, legFor(e), position, nowMs)

            // Slow signal, after a sideways leg with a usable direction: head that way.
            slow && move == Move.STEP_ASIDE && e.spreadDeg <= tuning.asideSpreadDeg -> startLeg(
                Move.WALK,
                e.direction,
                legFor(e),
                position,
                nowMs
            )

            else -> turnOrExplore(position, nowMs, e)
        }
    }

    private val slow get() = rate < tuning.walkBelowPerSec

    private fun turnOrExplore(position: Vec3, nowMs: Long, e: LocateEstimate?) =
        if (slow) explore(position, nowMs, e) else startSpin(position, nowMs)

    /** Zig-zag: sideways to the current guess, or round a square while there's no guess yet. */
    private fun explore(position: Vec3, nowMs: Long, e: LocateEstimate?) {
        if (e != null) {
            aside(e, position, nowMs)
        } else {
            val prev = legDir ?: Vec3(0f, 0f, 1f)
            startLeg(Move.STEP_ASIDE, Vec3(-prev.z, 0f, prev.x), asideLength, position, nowMs)
        }
    }

    private fun aside(e: LocateEstimate, position: Vec3, nowMs: Long) {
        asideSign = -asideSign
        val d = e.direction
        startLeg(Move.STEP_ASIDE, Vec3(-d.z * asideSign, 0f, d.x * asideSign), asideLength, position, nowMs)
    }

    private val asideLength get() = if (slow) tuning.slowAsideM else tuning.asideM

    private fun instruction(position: Vec3): Instruction = when (move) {
        Move.SPIN -> {
            val g = group
            val groups = groupsDone()
            Instruction(Move.SPIN, sectorsDone = (0 until sectors).map { groups[it / g] }, turnDegPerSec = turnDegPerSec)
        }

        Move.STEP_ASIDE, Move.WALK -> {
            val s = legStart ?: position
            val left = max(0f, legLength - hypot(position.x - s.x, position.z - s.z))
            Instruction(move, heading = legDir, metresLeft = left)
        }

        Move.FOUND -> Instruction(Move.FOUND)
    }

    companion object {
        const val SPIN_RADIUS_M = 1.0f
        const val LOST_M = 1.8f
        const val STUCK_MS = 3000L
        const val RATE_WINDOW_MS = 15_000L

        /** Angle (radians, positive = turn left) from the camera's facing to [heading], both horizontal. */
        fun relativeAngle(facingX: Float, facingZ: Float, heading: Vec3): Float {
            // AR world: y up, so a left turn rotates facing towards (fz, −fx)... use the 2-D cross product.
            val cross = facingX * heading.z - facingZ * heading.x
            val dot = facingX * heading.x + facingZ * heading.z
            return -atan2(cross, dot)
        }
    }
}
