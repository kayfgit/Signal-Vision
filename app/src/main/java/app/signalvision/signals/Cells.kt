package app.signalvision.signals

/** One mobile network cell the phone can hear. */
data class CellReading(
    /** "5G", "LTE", "3G", "2G"… */
    val tech: String,
    val dbm: Int,
    /** Android's 0 (none) … 4 (great) signal level. */
    val level: Int,
    /** The cell the phone is connected to (serving cell). */
    val registered: Boolean,
    val operator: String? = null
)

object Cells {
    /** Plausible signal strengths; Android reports unknown values as Int.MAX_VALUE. */
    val VALID_DBM = -150..-20

    fun valid(r: CellReading) = r.dbm in VALID_DBM

    /** The cells to show: serving cells first, then neighbours, strongest first, without unknown readings. */
    fun sorted(cells: List<CellReading>): List<CellReading> =
        cells.filter(::valid).sortedWith(compareByDescending<CellReading> { it.registered }.thenByDescending { it.dbm })

    fun quality(level: Int): String = when (level) {
        4 -> "great"
        3 -> "good"
        2 -> "fair"
        1 -> "poor"
        else -> "none"
    }

    /** One line for the AR heads-up display, e.g. "LTE · Vivo · -95 dBm · good". */
    fun summary(r: CellReading): String =
        listOfNotNull(r.tech, r.operator?.takeIf { it.isNotBlank() }, "${r.dbm} dBm", quality(r.level)).joinToString(" · ")

    /** 0..1 from the dBm value, for bars and colours (-120 dBm → 0, -70 dBm → 1). */
    fun strength(dbm: Int): Float = ((dbm + 120) / 50f).coerceIn(0f, 1f)
}
