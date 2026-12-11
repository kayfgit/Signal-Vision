package app.signalvision.signals

/** Names you give signals ("My watch"), kept by signal id. Storage lives in the signal log database. */
object SignalNames {
    const val MAX_LENGTH = 40

    private val spaces = Regex("\\s+")

    /** What to store for typed text: tidied and capped, or null to remove the name. */
    fun normalize(input: String): String? {
        val oneLine = input.filterNot { it.isISOControl() && !it.isWhitespace() }.replace(spaces, " ").trim()
        var end = minOf(oneLine.length, MAX_LENGTH)
        // Don't cut an emoji (or any surrogate pair) in half.
        if (end < oneLine.length && end > 0 && oneLine[end - 1].isHighSurrogate()) end--
        return oneLine.substring(0, end).trimEnd().ifEmpty { null }
    }

    /** Puts your names on a live list. */
    fun apply(sources: List<SignalSource>, names: Map<String, String>): List<SignalSource> = if (names.isEmpty()) {
        sources
    } else {
        sources.map { s -> names[s.id]?.let { s.copy(customName = it) } ?: s }
    }
}

/** The name to show: yours, else the one it broadcasts, else what its advertisement says it is, else its kind. */
val SignalSource.label: String
    get() = customName ?: name ?: identity?.label ?: if (kind == SignalKind.WIFI) "Hidden network" else "Unnamed device"

/** Who made it, best source first: a camera maker it's flagged for, then [SignalSource.maker], then its advertisement. */
val SignalSource.makerName: String?
    get() = vendor?.name ?: maker ?: identity?.maker
