package app.signalvision.locate

import java.io.File
import java.util.Locale
import java.util.stream.IntStream
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Before/after measurement on simulated searches (see [World] for what the simulation includes). Each
 * trial uses the same flat, transmitter and starting point for every method.
 *
 * A quick run (a few trials) is part of the normal test suite and checks the new search beats the old
 * one. For the full measurement: LOCATE_TRIALS=200 ./gradlew :app:testDebugUnitTest --tests '*LocatorBenchmarkTest*'
 * The report goes to app/build/reports/locate-benchmark.md.
 */
class LocatorBenchmarkTest {
    private val full = System.getenv("LOCATE_TRIALS") != null
    private val trials = System.getenv("LOCATE_TRIALS")?.toIntOrNull() ?: 10
    private val methods = System.getenv("LOCATE_METHODS")?.split(',')?.map { Method.valueOf(it.trim()) }
        ?: if (full) Method.entries else listOf(Method.OLD, Method.NEW)

    private val radios = System.getenv("LOCATE_RADIOS")?.split(',')?.map { SimRadio.valueOf(it.trim()) } ?: SimRadio.entries

    @Test
    fun newSearchBeatsTheOldOne() {
        val report = StringBuilder()
        report.appendLine("# Locate benchmark: $trials simulated searches per row\n")
        report.appendLine(
            "Errors are medians (90th percentile in brackets). Bearing = how far the arrow is off, seen from where the search started (3 m or more from the source)."
        )
        report.appendLine(
            "\"Found\" = you are within 1.5 m of the source. CRB = the lowest position error any unbiased estimator could reach with the same readings.\n"
        )
        val results = HashMap<Pair<SimRadio, Method>, List<List<Snapshot>>>()
        for (radio in radios) {
            report.appendLine("## ${radio.label}\n")
            report.appendLine("| Method | Time | Position error | Bearing error | Distance to source | Found | Has answer | CRB (median) |")
            report.appendLine("|---|---|---|---|---|---|---|---|")
            for (method in methods) {
                val crb = method == Method.NEW || method == Method.OLD
                val runs = IntStream.range(0, trials).parallel()
                    .mapToObj { Sim.run(1000L + it, radio, method, withCrb = crb) }
                    .toList()
                results[radio to method] = runs
                for ((ci, sec) in Sim.CHECKPOINTS.withIndex()) {
                    val snaps = runs.map { it[ci] }
                    val pos = snaps.map { it.positionErr }
                    val brg = snaps.map { it.bearingErrDeg }
                    val dist = snaps.map { it.userDistance }
                    val found = snaps.count { it.userDistance < 1.5 } * 100 / snaps.size
                    val has = snaps.count { it.hasEstimate } * 100 / snaps.size
                    report.appendLine(
                        "| ${method.label} | ${sec}s | ${f(Stats.median(pos))} m (${f(Stats.quantile(pos, 0.9))}) | " +
                            "${f0(
                                Stats.median(brg)
                            )}° (${f0(Stats.quantile(brg, 0.9))}°) | ${f(Stats.median(dist))} m | $found% | $has% | " +
                            (if (crb) "${f(Stats.median(snaps.map { it.crbM }))} m" else "") + " |"
                    )
                }
            }
            results[radio to Method.NEW]?.let { runs ->
                val all = runs.flatten().filter { it.inArc != null }
                val arc = all.count { it.inArc == true } * 100 / all.size.coerceAtLeast(1)
                val range = all.count { it.inRange == true } * 100 / all.size.coerceAtLeast(1)
                report.appendLine(
                    "\nHonesty of the new display (should be near 68%): truth inside the arrow's arc $arc%, inside the distance range $range%."
                )
            }
            report.appendLine()
        }
        val text = report.toString()
        println(text)
        File("build/reports").mkdirs()
        File("build/reports/locate-benchmark.md").writeText(text)

        if (Method.OLD in methods && Method.NEW in methods) {
            for (radio in radios) {
                val old = results.getValue(radio to Method.OLD)
                val new = results.getValue(radio to Method.NEW)
                // Every radio: after 30 s the arrow is far closer to the truth.
                val oldBearing = Stats.median(old.map { it[1].bearingErrDeg })
                val newBearing = Stats.median(new.map { it[1].bearingErrDeg })
                assertTrue("$radio bearing: new $newBearing° vs old $oldBearing°", newBearing < oldBearing)
                // Bluetooth and round-trip-time Wi-Fi: after 90 s the estimate is closer too. (Plain Wi-Fi
                // updates every 3 s; there neither method is reliably better on position, see the report.)
                if (radio != SimRadio.WIFI) {
                    val oldPos = Stats.median(old.map { it[3].positionErr })
                    val newPos = Stats.median(new.map { it[3].positionErr })
                    assertTrue("$radio position: new $newPos m vs old $oldPos m", newPos < oldPos)
                }
            }
        }
    }

    private fun f(x: Double) = String.format(Locale.US, "%.1f", x)

    private fun f0(x: Double) = String.format(Locale.US, "%.0f", x)
}
