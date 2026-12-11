package app.signalvision.locate

import app.signalvision.ar.Vec3
import java.io.File
import java.util.Locale
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Test

/**
 * How well the AR view's glow shows the source, in the same simulated searches as the other benchmarks
 * (see [World]), for several ways of turning the locator's belief into glow ([HeatStyle]).
 *
 * Per checkpoint: how much floor glows (level-weighted, m²), how often the real source glows at least
 * half-bright, how often a bright spot shows far from the source while the source itself stays dark
 * ("bright but wrong"), and how far off the marker is when placed at the posterior median vs. at the
 * glow's peak, plus how far off the marker's direction is from where the person stands.
 *
 * A quick run is part of the normal test suite. For the full measurement:
 * LOCATE_TRIALS=100 ./gradlew :app:testDebugUnitTest --tests '*GlowBenchmarkTest*'
 * The report goes to app/build/reports/glow-benchmark.md.
 */
class GlowBenchmarkTest {
    private val trials = System.getenv("LOCATE_TRIALS")?.toIntOrNull() ?: 6
    private val radios = System.getenv("LOCATE_RADIOS")?.split(',')?.map { SimRadio.valueOf(it.trim()) } ?: SimRadio.entries

    /** What one style showed at one checkpoint. */
    class Seen(
        val colouredM2: Double,
        val truthColoured: Boolean,
        val shown: Boolean,
        val wrongColoured: Boolean,
        val peakErrM: Double,
        val peakBearingDeg: Double?
    )

    class Probe(val medianErrM: Double, val medianBearingDeg: Double?, val seen: List<Seen>)

    @Test
    fun measureTheGlow() {
        val styles = STYLES
        val report = StringBuilder()
        report.appendLine("# The AR glow: $trials simulated searches per row\n")
        report.appendLine(
            "Coloured = floor clearly in colour on screen (glow level $COLOURED+; m², median). Shown = runs with " +
                "any colour at all. Source coloured = runs where the real source is in colour. Wrong colour = colour " +
                "more than 2 m from the source while the source itself isn't coloured (the misleading case). Marker = " +
                "distance from the marker to the source (median, 90th percentile in brackets) and the error of its " +
                "direction from where the person stands.\n"
        )
        for (radio in radios) {
            val runs = IntStream.range(0, trials).parallel()
                .mapToObj { seed -> Sim.run(1000L + seed, radio, Method.NEW, probe = { e, src, user -> probe(e, src, user, styles) }) }
                .toList()
            report.appendLine("## ${radio.label}\n")
            for ((ci, sec) in Sim.CHECKPOINTS.withIndex()) {
                val probes = runs.mapNotNull { it[ci].probe as Probe? }
                if (probes.isEmpty()) continue
                val med = probes.map { it.medianErrM }
                val medB = probes.mapNotNull { it.medianBearingDeg }
                report.appendLine("### After ${sec}s (${probes.size} estimates)\n")
                report.appendLine("| Glow | Coloured | Shown | Source coloured | Wrong colour | Marker | Marker direction |")
                report.appendLine("|---|---|---|---|---|---|---|")
                report.appendLine(
                    "| marker at median (0.16.0) | | | | | ${f(Stats.median(med))} m (${f(Stats.quantile(med, 0.9))}) | " +
                        "${f0(Stats.median(medB))}° (${f0(Stats.quantile(medB, 0.9))}°) |"
                )
                for ((si, style) in styles.withIndex()) {
                    val s = probes.map { it.seen[si] }
                    val lit = s.map { it.colouredM2 }
                    val shownPct = s.count { it.shown } * 100 / s.size
                    val litPct = s.count { it.truthColoured } * 100 / s.size
                    val wrongPct = s.count { it.wrongColoured } * 100 / s.size
                    val pk = s.map { it.peakErrM }
                    val pkB = s.mapNotNull { it.peakBearingDeg }
                    report.appendLine(
                        "| ${style.first} | ${f(Stats.median(lit))} | $shownPct% | $litPct% | $wrongPct% | " +
                            "${f(Stats.median(pk))} m (${f(Stats.quantile(pk, 0.9))}) | " +
                            "${f0(Stats.median(pkB))}° (${f0(Stats.quantile(pkB, 0.9))}°) |"
                    )
                }
                report.appendLine()
            }
        }
        val text = report.toString()
        println(text)
        File("build/reports").mkdirs()
        File("build/reports/glow-benchmark.md").writeText(text)
    }

    private fun probe(e: LocateEstimate?, src: Vec3, user: Vec3, styles: List<Pair<String, HeatStyle>>): Probe? {
        val c = e?.candidates ?: return null
        val far = hypot(src.x - user.x, src.z - user.z) >= 1.5
        val trueBearing = atan2(src.z - user.z, src.x - user.x).toDouble()
        fun bearingErr(x: Float, z: Float): Double? {
            if (!far || hypot(x - user.x, z - user.z) < 0.3) return null
            val d = atan2(z - user.z, x - user.x) - trueBearing
            return abs(Walker.angleDiff(d, 0.0)) * 180 / PI
        }
        val seen = styles.map { (_, style) ->
            val heat = Heat.from(c, style)!!
            var lit = 0.0
            var any = false
            var wrong = false
            for (iz in 0 until heat.nz) {
                for (ix in 0 until heat.nx) {
                    val level = (heat.levels[ix + iz * heat.nx].toInt() and 0xFF) / 255.0
                    if (level >= COLOURED) {
                        lit += heat.cellM * heat.cellM
                        any = true
                        val x = heat.x0 + (ix + 0.5f) * heat.cellM
                        val z = heat.z0 + (iz + 0.5f) * heat.cellM
                        if (hypot(x - src.x, z - src.z) > 2.0) wrong = true
                    }
                }
            }
            val truth = heat.level(src.x, src.z).toDouble()
            val px = heat.peakX
            val pz = heat.peakZ
            Seen(lit, truth >= COLOURED, any, wrong && truth < COLOURED, hypot(px - src.x, pz - src.z).toDouble(), bearingErr(px, pz))
        }
        val p = e.position
        return Probe(hypot(p.x - src.x, p.z - src.z).toDouble(), bearingErr(p.x, p.z), seen)
    }

    private fun f(x: Double) = String.format(Locale.US, "%.1f", x)

    private fun f0(x: Double) = String.format(Locale.US, "%.0f", x)

    companion object {
        /** The shader's colour is half on at this glow level (smoothstep 0.05..0.6). */
        const val COLOURED = 0.33

        val STYLES = listOf(
            "50/90 (0.16.0)" to HeatStyle(sureAreaM2 = Double.POSITIVE_INFINITY),
            "30/70" to HeatStyle(brightMass = 0.3, edgeMass = 0.7, sureAreaM2 = Double.POSITIVE_INFINITY),
            "50/90, fade past 4 m²" to HeatStyle(sureAreaM2 = 4.0, unsureDim = 0.0),
            "50/90, fade past 8 m² (0.16.1)" to HeatStyle(),
            "40/80, fade past 4 m²" to HeatStyle(brightMass = 0.4, edgeMass = 0.8, sureAreaM2 = 4.0, unsureDim = 0.0),
            "30/70, fade past 4 m²" to HeatStyle(brightMass = 0.3, edgeMass = 0.7, sureAreaM2 = 4.0, unsureDim = 0.0)
        )
    }
}
