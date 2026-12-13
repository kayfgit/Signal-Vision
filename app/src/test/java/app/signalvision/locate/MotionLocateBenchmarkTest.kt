package app.signalvision.locate

import java.io.File
import java.util.Locale
import java.util.stream.IntStream
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Locate loses without the camera: the same simulated searches (see [World]) with positions from
 * the camera's tracking versus from counted steps and the rotation sensor (see [MotionModel]).
 *
 * A quick run is part of the normal test suite. For the full measurement:
 * LOCATE_TRIALS=200 ./gradlew :app:testDebugUnitTest --tests '*MotionLocateBenchmarkTest*'
 * The report goes to app/build/reports/locate-motion-benchmark.md.
 */
class MotionLocateBenchmarkTest {
    private val trials = System.getenv("LOCATE_TRIALS")?.toIntOrNull() ?: 10
    private val radios = System.getenv("LOCATE_RADIOS")?.split(',')?.map { SimRadio.valueOf(it.trim()) } ?: SimRadio.entries

    @Test
    fun locateStillWorksWithoutTheCamera() {
        val report = StringBuilder()
        report.appendLine("# Locate with the camera vs motion sensors only: $trials simulated searches per row\n")
        report.appendLine("Errors are medians (90th percentile in brackets), as in locate-benchmark.md.\n")
        val bearing30 = HashMap<Pair<SimRadio, Tracking>, Double>()
        for (radio in radios) {
            report.appendLine("## ${radio.label}\n")
            report.appendLine("| Tracking | Time | Position error | Bearing error | Distance to source | Found |")
            report.appendLine("|---|---|---|---|---|---|")
            for (tracking in Tracking.entries) {
                val runs = IntStream.range(0, trials).parallel()
                    .mapToObj { Sim.run(1000L + it, radio, Method.NEW, tracking = tracking) }
                    .toList()
                for ((ci, sec) in Sim.CHECKPOINTS.withIndex()) {
                    val snaps = runs.map { it[ci] }
                    val pos = snaps.map { it.positionErr }
                    val brg = snaps.map { it.bearingErrDeg }
                    val dist = snaps.map { it.userDistance }
                    val found = snaps.count { it.userDistance < 1.5 } * 100 / snaps.size
                    if (sec == 30) bearing30[radio to tracking] = Stats.median(brg)
                    report.appendLine(
                        "| ${tracking.label} | ${sec}s | ${f(Stats.median(pos))} m (${f(Stats.quantile(pos, 0.9))}) | " +
                            "${f0(Stats.median(brg))}° (${f0(Stats.quantile(brg, 0.9))}°) | ${f(Stats.median(dist))} m | $found% |"
                    )
                }
            }
            report.appendLine()
        }
        val text = report.toString()
        println(text)
        File("build/reports").mkdirs()
        File("build/reports/locate-motion-benchmark.md").writeText(text)

        // Without the camera the arrow is still far better than a guess (a guess is off by 90° on average).
        for (radio in radios) {
            val b = bearing30.getValue(radio to Tracking.MOTION)
            assertTrue("$radio: arrow off by $b° after 30 s without the camera", b < 45.0)
        }
    }

    private fun f(x: Double) = String.format(Locale.US, "%.1f", x)

    private fun f0(x: Double) = String.format(Locale.US, "%.0f", x)
}
