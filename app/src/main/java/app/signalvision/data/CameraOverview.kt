package app.signalvision.data

import kotlin.math.floor

/**
 * Where the zoomed-out map gets its cameras: how many there are in every square of the world, and the
 * cameras of a large area (a whole country) with only the few tags the map needs to draw them.
 */
interface OverviewSource {
    /** Short label for error messages, e.g. the host name. */
    val name: String

    /** Camera counts for the whole world, per [CountGrid.CELL_DEG] square. */
    suspend fun fetchCounts(): Map<Long, Int>

    /** The cameras in [bbox] with only [OverviewSource.LIGHT_KEYS] for tags. */
    suspend fun fetchLight(bbox: BBox): List<Camera>

    companion object {
        /** What the map needs to draw a camera: its kind ([TagParser.kind]) and its view cone. */
        val LIGHT_KEYS =
            listOf("highway", "enforcement", "surveillance", "surveillance:type", "camera:type", "camera:direction", "direction")
    }
}

/** How many mapped cameras each [CELL_DEG]-degree square of the world holds. */
class CountGrid(val counts: Map<Long, Int>, val fetchedAt: Long) {
    /** One square: its centre and how many cameras it holds. */
    data class Cell(val key: Long, val lat: Double, val lon: Double, val count: Int)

    val total: Long = counts.values.sumOf { it.toLong() }

    fun count(lat: Double, lon: Double): Int = counts[key(index(lat), index(lon))] ?: 0

    /** Cameras in the squares that [bbox] touches (an upper bound for the box itself). */
    fun estimate(bbox: BBox): Long {
        val la0 = index(bbox.south)
        val la1 = index(bbox.north)
        val lo0 = index(bbox.west)
        val lo1 = index(bbox.east)
        var n = 0L
        for ((k, c) in counts) {
            val la = CameraRepository.latIndex(k)
            val lo = CameraRepository.lonIndex(k)
            if (la in la0..la1 && lo in lo0..lo1) n += c
        }
        return n
    }

    fun cells(): List<Cell> = counts.map { (k, n) ->
        Cell(k, (CameraRepository.latIndex(k) + 0.5) * CELL_DEG, (CameraRepository.lonIndex(k) + 0.5) * CELL_DEG, n)
    }

    companion object {
        const val CELL_DEG = 0.5

        fun index(deg: Double) = floor(deg / CELL_DEG).toInt()
        fun key(latIdx: Int, lonIdx: Int) = CameraRepository.key(latIdx, lonIdx)
    }
}

/** Reads SPARQL tab-separated results (RFC-style TSV as QLever sends it). */
internal object SparqlTsv {
    /** Rows of decoded values; an unbound value is null. The header line is skipped. */
    fun rows(body: String): Sequence<List<String?>> = body.lineSequence().drop(1).filter { it.isNotEmpty() }.map { line ->
        line.split('\t').map(::value)
    }

    /** An IRI without its brackets, a literal without its quotes, language tag or datatype, a number as is. */
    fun value(term: String): String? {
        if (term.isEmpty()) return null
        if (term.startsWith("<") && term.endsWith(">")) return term.substring(1, term.length - 1)
        if (term.startsWith("\"")) {
            val end = term.lastIndexOf('"')
            if (end <= 0) return term
            return unescape(term.substring(1, end))
        }
        return term
    }

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                out.append(
                    when (val n = s[i + 1]) {
                        't' -> '\t'
                        'n' -> '\n'
                        'r' -> '\r'
                        else -> n
                    }
                )
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
