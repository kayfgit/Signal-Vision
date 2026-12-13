package app.signalvision.roomcheck

import app.signalvision.signals.Assessment
import app.signalvision.signals.DeviceType
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.Suspicion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCheckTest {

    private fun wifi(
        id: String,
        rssi: Float,
        name: String? = id,
        level: Suspicion = Suspicion.NONE,
        reason: String = "Made by Hikvision, a camera maker"
    ) = SignalSource(
        id = "WIFI:$id",
        kind = SignalKind.WIFI,
        address = "00:00:00:00:00:01",
        name = name,
        vendor = null,
        assessment = if (level == Suspicion.NONE) Assessment.NONE else Assessment(level, listOf(reason)),
        rssi = rssi.toInt(),
        smoothedRssi = rssi,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = 2437,
        txPower = null,
        privateAddress = false
    )

    private fun tracker(id: String, rssi: Float, custom: String? = null) = SignalSource(
        id = "BLE:$id",
        kind = SignalKind.BLE,
        address = "6E:00:00:00:00:01",
        name = null,
        vendor = null,
        assessment = Assessment.NONE,
        rssi = rssi.toInt(),
        smoothedRssi = rssi,
        firstSeenMs = 0,
        lastSeenMs = 0,
        frequencyMhz = null,
        txPower = null,
        privateAddress = true,
        customName = custom,
        identity = Identity("AirTag", DeviceType.TRACKER, "Apple", "fp", Identity.MODEL)
    )

    @Test
    fun keepsTheStrongestLevelWhileYouWalk() {
        val sweep = RadioSweep()
        sweep.offer(listOf(wifi("cam", -80f, level = Suspicion.LIKELY)))
        sweep.offer(listOf(wifi("cam", -55f, level = Suspicion.LIKELY)))
        sweep.offer(listOf(wifi("cam", -85f, level = Suspicion.LIKELY)))
        val f = sweep.findings().single()
        assertEquals("Passing close once is enough", Severity.LOOK, f.severity)
        assertEquals("WIFI:cam", f.signalId)
        assertTrue(f.detail, f.detail.contains("probably in this room"))
    }

    @Test
    fun cameraLikeSignalsAreRatedByHowSureAndHowClose() {
        val sweep = RadioSweep()
        sweep.offer(
            listOf(
                wifi("likely-near", -50f, level = Suspicion.LIKELY),
                wifi("likely-far", -82f, level = Suspicion.LIKELY),
                wifi("possible-near", -60f, level = Suspicion.POSSIBLE, reason = "Name: mentions a camera"),
                wifi("possible-far", -85f, level = Suspicion.POSSIBLE, reason = "Name: mentions a camera"),
                wifi("router", -40f)
            )
        )
        val bySignal = sweep.findings().associate { it.signalId to it.severity }
        assertEquals(
            mapOf(
                "WIFI:likely-near" to Severity.LOOK,
                "WIFI:likely-far" to Severity.CHECK,
                "WIFI:possible-near" to Severity.CHECK,
                "WIFI:possible-far" to Severity.INFO
            ),
            bySignal
        )
        assertEquals(5, sweep.heard)
        assertEquals(4, sweep.cameraLike)
    }

    @Test
    fun findingsAreOrderedBySeverityThenStrength() {
        val sweep = RadioSweep()
        sweep.offer(
            listOf(
                wifi("far", -80f, level = Suspicion.LIKELY),
                wifi("near2", -60f, level = Suspicion.LIKELY),
                wifi("near1", -45f, level = Suspicion.LIKELY)
            )
        )
        assertEquals(listOf("WIFI:near1", "WIFI:near2", "WIFI:far"), sweep.findings().map { it.signalId })
    }

    @Test
    fun trackersNearbyAreWorthALookUnlessTheyreYours() {
        val sweep = RadioSweep()
        sweep.offer(listOf(tracker("tag", -60f), tracker("mine", -50f, custom = "My keys"), tracker("far", -90f)))
        val findings = sweep.findings { it.customName != null }
        assertEquals(listOf("BLE:tag"), findings.map { it.signalId })
        assertEquals(Severity.CHECK, findings.single().severity)
        assertEquals(3, sweep.trackers)
    }

    @Test
    fun signalsWithoutALevelAreIgnored() {
        val sweep = RadioSweep()
        sweep.offer(listOf(wifi("new", Float.NaN, level = Suspicion.LIKELY)))
        assertEquals(0, sweep.heard)
    }

    @Test
    fun whatYouSawCountsMost() {
        val r = RoomCheck.report(emptyList(), radioHeard = 12, radioSkipped = false, lens = Answer.SAW_SOMETHING, ir = Answer.NOTHING)
        assertEquals(Verdict.LOOK_CLOSER, r.verdict)
        assertEquals("You saw a possible lens", r.findings.first().title)
    }

    @Test
    fun verdictFollowsTheWorstFinding() {
        val check = Finding(Severity.CHECK, "t", "d")
        val info = Finding(Severity.INFO, "t", "d")
        assertEquals(Verdict.WORTH_A_LOOK, RoomCheck.report(listOf(info, check), 5, false, Answer.NOTHING, Answer.NOTHING).verdict)
        assertEquals(Verdict.NOTHING_FOUND, RoomCheck.report(listOf(info), 5, false, Answer.NOTHING, Answer.NOTHING).verdict)
    }

    @Test
    fun cleanCheckSaysSoButNotThatThereAreNoCameras() {
        val r = RoomCheck.report(emptyList(), 23, false, Answer.NOTHING, Answer.NOTHING)
        assertEquals(Verdict.NOTHING_FOUND, r.verdict)
        assertTrue(r.steps.all { it.done })
        assertEquals("Signals: 23 signals heard, nothing camera-like close by", r.steps.first().text)
        val text = RoomCheck.shareText(r, "13 Dec 2026, 14:05")
        assertTrue(text.contains("Result: Nothing found"))
        // The limits travel with the report.
        RoomCheck.limits.forEach { assertTrue(text.contains(it)) }
    }

    @Test
    fun aRadioStepThatHeardNothingDidNotRun() {
        val r = RoomCheck.report(emptyList(), 0, false, Answer.SKIPPED, Answer.SKIPPED)
        assertEquals(Verdict.INCOMPLETE, r.verdict)
        assertEquals("Signals: couldn't scan", r.steps.first().text)
        assertFalse(r.steps.first().done)
    }

    @Test
    fun skippedStepsAreSaidInTheSummary() {
        val r = RoomCheck.report(emptyList(), 10, false, Answer.NOTHING, Answer.SKIPPED)
        assertEquals(Verdict.NOTHING_FOUND, r.verdict)
        assertEquals("Nothing found in the steps you did.", RoomCheck.summary(r))
        assertEquals("Night-vision check: skipped", r.steps.last().text)
    }

    @Test
    fun sharedTextLeavesOutAddresses() {
        val sweep = RadioSweep()
        sweep.offer(listOf(wifi("IPC365-1234", -50f, level = Suspicion.LIKELY)))
        val r = RoomCheck.report(sweep.findings(), sweep.heard, false, Answer.NOTHING, Answer.NOTHING)
        val text = RoomCheck.shareText(r, "now")
        assertTrue(text.contains("IPC365-1234"))
        assertFalse(text.contains("00:00:00:00:00:01"))
    }
}
