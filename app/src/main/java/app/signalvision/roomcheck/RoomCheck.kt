package app.signalvision.roomcheck

import app.signalvision.signals.DeviceType
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import app.signalvision.signals.label

/** The parts of a room check, in order. */
enum class Step { INTRO, RADIO, LENS, IR, RESULT }

/** What you said after looking with the camera. */
enum class Answer { NOTHING, SAW_SOMETHING, SKIPPED }

/** How much a finding matters: [LOOK] red, [CHECK] amber, [INFO] grey. */
enum class Severity { LOOK, CHECK, INFO }

/**
 * One thing the check found.
 * @property signalId the signal it's about, so the finder can open on it; null for what you saw yourself.
 */
data class Finding(
    val severity: Severity,
    val title: String,
    val detail: String,
    val signalId: String? = null,
    val kind: SignalKind? = null
)

enum class Verdict(val headline: String) {
    /** Something you should look at before you settle in. */
    LOOK_CLOSER("Something to check"),

    /** Nothing close by, but something worth a glance. */
    WORTH_A_LOOK("Worth a look"),

    /** Every step that ran came back clean. */
    NOTHING_FOUND("Nothing found"),

    /** Every step was skipped or couldn't run. */
    INCOMPLETE("Check not finished")
}

/** How each step went, for the summary. */
data class StepSummary(val step: Step, val text: String, val done: Boolean)

data class Report(
    val verdict: Verdict,
    val findings: List<Finding>,
    val steps: List<StepSummary>,
    /** Signals heard during the radio step. */
    val heard: Int
)

/**
 * Collects what the scanners hear during the radio step. Fed a snapshot of the signal list every tick;
 * keeps each signal's strongest smoothed level, since you walk around and pass close to a source once.
 * Not thread-safe: use from one thread.
 */
class RadioSweep {

    private class Seen(var source: SignalSource, var peak: Float)

    private val seen = LinkedHashMap<String, Seen>()

    fun offer(sources: List<SignalSource>) {
        for (s in sources) {
            if (s.smoothedRssi.isNaN()) continue
            val e = seen[s.id]
            if (e == null) {
                seen[s.id] = Seen(s, s.smoothedRssi)
            } else {
                e.source = s
                if (s.smoothedRssi > e.peak) e.peak = s.smoothedRssi
            }
        }
    }

    val heard: Int get() = seen.size

    /** Signals heard that look like cameras, for the live count. */
    val cameraLike: Int get() = seen.values.count { it.source.assessment.level != Suspicion.NONE }

    /** Trackers heard, for the live count. */
    val trackers: Int get() = seen.values.count { it.source.isTracker }

    fun reset() = seen.clear()

    /**
     * What's worth telling you. [isMine]: trackers you've named or told tracker alerts are yours.
     * Strongest first within each severity.
     */
    fun findings(isMine: (SignalSource) -> Boolean = { false }): List<Finding> {
        val out = ArrayList<Pair<Float, Finding>>()
        for (e in seen.values) {
            val s = e.source
            val near = e.peak >= NEAR_DBM
            val level = s.assessment.level
            if (level != Suspicion.NONE) {
                val severity = when {
                    level == Suspicion.LIKELY && near -> Severity.LOOK
                    level == Suspicion.LIKELY || near -> Severity.CHECK
                    else -> Severity.INFO
                }
                val what = if (s.kind == SignalKind.WIFI) "network" else "device"
                val title = if (level == Suspicion.LIKELY) "Camera-like $what" else "Possibly a camera"
                val where = if (near) {
                    "Strong signal: probably in this room or right next to it."
                } else {
                    "Weak signal: probably another room or outside."
                }
                val why = s.assessment.reasons.firstOrNull()
                out += e.peak to Finding(severity, "$title: ${s.label}", listOfNotNull(why, where).joinToString(". "), s.id, s.kind)
                continue
            }
            if (s.isTracker && e.peak >= TRACKER_NEAR_DBM && !isMine(s)) {
                out += e.peak to Finding(
                    Severity.CHECK,
                    "Tracker nearby: ${s.label}",
                    "Could be someone's keys or bag. If it isn't yours and nobody else is here, find it.",
                    s.id,
                    s.kind
                )
            }
        }
        return out.sortedWith(
            compareBy<Pair<Float, Finding>> {
                it.second.severity.ordinal
            }.thenByDescending { it.first }
        ).map { it.second }
    }

    companion object {
        /**
         * Strongest level that counts as "in this room or right next to it". Through one wall, a phone usually hears
         * a camera a few metres away at about -55 to -70 dBm; from across a building, below -75.
         */
        const val NEAR_DBM = -67f

        /** Trackers are quieter than routers, so a little more room. */
        const val TRACKER_NEAR_DBM = -75f

        /** How long the radio step listens. Android allows about 4 Wi-Fi scans per 2 minutes, so 2–3 scans fit. */
        const val DURATION_MS = 40_000L

        /** When you may finish the radio step early (at least one Wi-Fi scan has usually come back). */
        const val MIN_DURATION_MS = 15_000L
    }
}

val SignalSource.isTracker: Boolean get() = identity?.type == DeviceType.TRACKER

object RoomCheck {

    /** What no phone app can see, said on every result so "nothing found" isn't read as "no cameras". */
    val limits = listOf(
        "Cameras that join the building's Wi-Fi like any other device don't broadcast a network of their own, so a scan can't see them.",
        "Wired cameras, and ones that only record to a memory card, send no signal at all.",
        "A lens that's covered, tiny or angled away may not reflect the flash."
    )

    /**
     * Puts the steps together. [radioHeard] is 0 when the radio step couldn't scan (or was skipped), which
     * counts as not done: a real room always has some signals around.
     */
    fun report(radioFindings: List<Finding>, radioHeard: Int, radioSkipped: Boolean, lens: Answer, ir: Answer): Report {
        val findings = ArrayList<Finding>()
        if (lens == Answer.SAW_SOMETHING) {
            findings += Finding(
                Severity.LOOK,
                "You saw a possible lens",
                "Look closely at that spot with a flashlight. A camera lens shows a small round glint that stays as you move."
            )
        }
        if (ir == Answer.SAW_SOMETHING) {
            findings += Finding(
                Severity.LOOK,
                "You saw a possible night-vision light",
                "Small purple-white dots, often in a ring, that stay on in the dark. Check what device they're on."
            )
        }
        findings += radioFindings
        findings.sortBy { it.severity.ordinal }

        val radioDone = !radioSkipped && radioHeard > 0
        val radioIssues = radioFindings.count { it.severity != Severity.INFO }
        val steps = listOf(
            StepSummary(
                Step.RADIO,
                when {
                    radioSkipped -> "Signals: skipped"
                    radioHeard == 0 -> "Signals: couldn't scan"
                    radioIssues == 0 -> "Signals: ${plural(radioHeard, "signal")} heard, nothing camera-like close by"
                    else -> "Signals: ${plural(radioHeard, "signal")} heard, $radioIssues to check"
                },
                radioDone
            ),
            StepSummary(Step.LENS, "Lens check: ${answerText(lens)}", lens != Answer.SKIPPED),
            StepSummary(Step.IR, "Night-vision check: ${answerText(ir)}", ir != Answer.SKIPPED)
        )
        val verdict = when {
            findings.any { it.severity == Severity.LOOK } -> Verdict.LOOK_CLOSER
            findings.any { it.severity == Severity.CHECK } -> Verdict.WORTH_A_LOOK
            steps.none { it.done } -> Verdict.INCOMPLETE
            else -> Verdict.NOTHING_FOUND
        }
        return Report(verdict, findings, steps, radioHeard)
    }

    /** A one-line explanation under the verdict. */
    fun summary(report: Report): String = when (report.verdict) {
        Verdict.LOOK_CLOSER -> "Have a closer look at the items below before you settle in."

        Verdict.WORTH_A_LOOK -> "Nothing points at this room for sure, but these are worth a glance."

        Verdict.NOTHING_FOUND ->
            if (report.steps.all {
                    it.done
                }
            ) {
                "No camera signals, lenses or night-vision lights found."
            } else {
                "Nothing found in the steps you did."
            }

        Verdict.INCOMPLETE -> "Every step was skipped or couldn't run."
    }

    /**
     * Plain text to share. Names of networks and devices are included (they're broadcast openly); addresses and
     * your location are not.
     */
    fun shareText(report: Report, whenText: String): String = buildString {
        appendLine("Room check · $whenText")
        appendLine("Result: ${report.verdict.headline}. ${summary(report)}")
        if (report.findings.isNotEmpty()) {
            appendLine()
            report.findings.forEach { appendLine("${marker(it.severity)} ${it.title}. ${it.detail}") }
        }
        appendLine()
        report.steps.forEach { appendLine("· ${it.text}") }
        appendLine()
        appendLine("What a phone can't see:")
        limits.forEach { appendLine("· $it") }
        append("Checked with Signal Vision, which only listens and keeps everything on the phone.")
    }

    private fun marker(s: Severity) = when (s) {
        Severity.LOOK -> "[!]"
        Severity.CHECK -> "[?]"
        Severity.INFO -> "[i]"
    }

    private fun answerText(a: Answer) = when (a) {
        Answer.NOTHING -> "nothing seen"
        Answer.SAW_SOMETHING -> "you saw something"
        Answer.SKIPPED -> "skipped"
    }

    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
}
