package app.signalvision.signals

/**
 * Who registered a MAC address prefix (IEEE registry, `assets/mac_makers.tsv` by tools/gen_mac_makers.py).
 * Kept as sorted arrays rather than a map: 54k prefixes in well under a megabyte of memory.
 */
class MacMakers private constructor(private val names: Array<String>, private val prefixes: LongArray, private val nameIndex: IntArray) {

    val size get() = prefixes.size

    /** The maker of [mac], longest registered prefix first. Null for made-up (locally administered) addresses. */
    fun name(mac: String): String? {
        if (Mac.isLocallyAdministered(mac)) return null
        val hex = Mac.hexDigits(mac)
        if (hex.length != 12) return null
        for (digits in intArrayOf(9, 7, 6)) {
            val key = key(hex.take(digits)) ?: continue
            val at = prefixes.binarySearch(key)
            if (at >= 0) return names[nameIndex[at]]
        }
        return null
    }

    companion object {
        val EMPTY = MacMakers(emptyArray(), LongArray(0), IntArray(0))

        /** A prefix and its length in one sortable number, so 6-, 7- and 9-digit prefixes can share one array. */
        private fun key(hex: String): Long? = hex.toLongOrNull(16)?.let { (it shl 4) or hex.length.toLong() }

        fun parse(text: String): MacMakers {
            val names = ArrayList<String>()
            val keys = ArrayList<Long>()
            val idx = ArrayList<Int>()
            var inPrefixes = false
            for (line in text.lineSequence()) {
                if (line.isEmpty() || line.startsWith("#")) continue
                if (!inPrefixes) {
                    if (line == "--") inPrefixes = true else names += line
                    continue
                }
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val k = key(line.substring(0, tab)) ?: continue
                val i = line.substring(tab + 1).toIntOrNull(16) ?: continue
                if (i !in names.indices) continue
                keys += k
                idx += i
            }
            val order = keys.indices.sortedBy { keys[it] }
            return MacMakers(
                names.toTypedArray(),
                LongArray(order.size) { keys[order[it]] },
                IntArray(order.size) { idx[order[it]] }
            )
        }
    }
}
