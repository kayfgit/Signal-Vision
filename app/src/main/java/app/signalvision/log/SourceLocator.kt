package app.signalvision.log

import app.signalvision.ar.FitProblem
import app.signalvision.ar.FitSpec
import app.signalvision.ar.Reading
import app.signalvision.ar.SourceModel
import app.signalvision.ar.Vec3
import app.signalvision.data.Geo
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/** Where a logged signal most likely comes from. */
data class SourceEstimate(
    /** Best guess from the path-loss fit, or null if there isn't enough data for one ([problem] says why). */
    val lat: Double?,
    val lon: Double?,
    /** Typical mismatch between the fit and the readings, dB. */
    val fitErrorDb: Float?,
    /** Roughly how far off the best guess may be, metres. */
    val uncertaintyM: Float?,
    val problem: FitProblem?,
    /** Power-weighted centre of where it was heard: always available, but only ever inside the walked area. */
    val centroidLat: Double,
    val centroidLon: Double,
    val strongestRssi: Int,
    val cells: List<HeatCell>
)

/**
 * Turns the logged GPS readings of one signal into a heat grid and a location estimate. Readings are
 * first averaged into [cellMeters] squares, which evens out GPS jitter and places walked over many
 * times, then the outdoor path-loss fit runs on the squares.
 */
object SourceLocator {
    const val CELL_METERS = 4f

    /** Readings further than this from the strongest one are left out of the estimate (still drawn on the map). */
    const val HEARING_RANGE_M = 150.0

    /** At most this many grid steps across the search area, whatever its size. */
    private const val MAX_GRID_STEPS = 60f

    /** Coarser grid for big areas, so a long walk can't make the search explode. */
    private fun boundedSpec(readings: List<Reading>, spec: FitSpec): FitSpec {
        val extent = maxOf(
            readings.maxOf { it.position.x } - readings.minOf { it.position.x },
            readings.maxOf { it.position.z } - readings.minOf { it.position.z }
        ) + 2 * spec.marginM
        val step = maxOf(spec.coarseStepM, extent / MAX_GRID_STEPS)
        return if (step == spec.coarseStepM) spec else spec.copy(coarseStepM = step)
    }

    fun locate(samples: List<GeoSample>, cellMeters: Float = CELL_METERS, spec: FitSpec = FitSpec.OUTDOOR): SourceEstimate? {
        if (samples.isEmpty()) return null
        val frame = LocalFrame.around(samples)
        val cells = bin(samples, frame, cellMeters)
        // Phones hear Wi-Fi and Bluetooth only so far: readings far from where it was strongest are noise or
        // a different spot entirely, and would only slow the fit down.
        val strongest = cells.maxBy { it.rssi }
        val near = cells.filter { Geo.distance(it.lat, it.lon, strongest.lat, strongest.lon) <= HEARING_RANGE_M }
        val readings = near.map { Reading(Vec3(frame.eastOf(it.lon), 0f, frame.northOf(it.lat)), it.rssi) }
        val problem = SourceModel.problem(readings, spec)
        val fit = if (problem == null) SourceModel.fit(readings, boundedSpec(readings, spec)) else null

        val best = strongest.rssi
        var w = 0.0
        var la = 0.0
        var lo = 0.0
        for (c in near) {
            // Relative received power: 3 dB weaker counts half as much, 10 dB weaker a tenth.
            val weight = 10.0.pow((c.rssi - best) / 10.0)
            w += weight
            la += c.lat * weight
            lo += c.lon * weight
        }
        return SourceEstimate(
            lat = fit?.let { frame.lat(it.position.z) },
            lon = fit?.let { frame.lon(it.position.x) },
            fitErrorDb = fit?.rmsDb,
            uncertaintyM = fit?.uncertaintyM,
            problem = problem,
            centroidLat = la / w,
            centroidLon = lo / w,
            strongestRssi = best,
            cells = cells
        )
    }

    /** Averages readings into squares of [cellMeters]. */
    fun bin(samples: List<GeoSample>, frame: LocalFrame, cellMeters: Float = CELL_METERS): List<HeatCell> {
        class Acc {
            var lat = 0.0
            var lon = 0.0
            var rssi = 0.0
            var n = 0
        }
        val grid = LinkedHashMap<Long, Acc>()
        for (s in samples) {
            val cx = floor(frame.eastOf(s.lon) / cellMeters).toLong()
            val cz = floor(frame.northOf(s.lat) / cellMeters).toLong()
            val a = grid.getOrPut((cx shl 32) xor (cz and 0xFFFFFFFFL)) { Acc() }
            a.lat += s.lat
            a.lon += s.lon
            a.rssi += s.rssi
            a.n++
        }
        return grid.values.map { HeatCell(it.lat / it.n, it.lon / it.n, (it.rssi / it.n).roundToInt(), it.n) }
    }
}
