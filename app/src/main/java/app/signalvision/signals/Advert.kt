package app.signalvision.signals

/**
 * The parts of a Bluetooth LE advertisement the app reads, parsed from the raw bytes (a list of
 * length-type-data structures; Bluetooth Core Specification Supplement, Part A).
 */
class Advert(
    /** Flags (type 0x01), e.g. 0x06 = general discoverable, no classic Bluetooth. */
    val flags: Int? = null,
    val name: String? = null,
    val txPower: Int? = null,
    /** Appearance (type 0x19): what kind of device it says it is. */
    val appearance: Int? = null,
    /** 16-bit service UUIDs it lists (types 0x02 and 0x03). */
    val serviceUuids: List<Int> = emptyList(),
    /** Service data by 16-bit UUID (type 0x16), without the UUID bytes. */
    val serviceData: Map<Int, ByteArray> = emptyMap(),
    /** Manufacturer data by company ID (type 0xFF), without the company ID bytes. */
    val manufacturerData: Map<Int, ByteArray> = emptyMap()
) {
    companion object {
        /** Parses raw advertisement bytes; null if there are none. Never throws on bad data: it stops at the first broken field. */
        fun parse(bytes: ByteArray?): Advert? {
            if (bytes == null || bytes.isEmpty()) return null
            var flags: Int? = null
            var name: String? = null
            var tx: Int? = null
            var appearance: Int? = null
            val uuids = ArrayList<Int>()
            val serviceData = LinkedHashMap<Int, ByteArray>()
            val makers = LinkedHashMap<Int, ByteArray>()
            var i = 0
            while (i < bytes.size) {
                val len = bytes[i].toInt() and 0xFF
                // The length byte counts the type byte and the data; a field that runs past the end is broken.
                if (len == 0 || i + len >= bytes.size) break
                val type = bytes[i + 1].toInt() and 0xFF
                val start = i + 2
                val end = i + 1 + len // exclusive
                val n = end - start
                when (type) {
                    0x01 -> if (n >= 1) flags = bytes[start].toInt() and 0xFF
                    0x02, 0x03 -> for (j in start until end - 1 step 2) uuids += u16(bytes, j)
                    0x08, 0x09 -> if (n > 0) name = String(bytes, start, n, Charsets.UTF_8).trim('\u0000').trim().ifEmpty { null } ?: name
                    0x0A -> if (n >= 1) tx = bytes[start].toInt()
                    0x16 -> if (n >= 2) serviceData[u16(bytes, start)] = bytes.copyOfRange(start + 2, end)
                    0x19 -> if (n >= 2) appearance = u16(bytes, start)
                    0xFF -> if (n >= 2) makers[u16(bytes, start)] = bytes.copyOfRange(start + 2, end)
                }
                i = end
            }
            return Advert(flags, name, tx, appearance, uuids, serviceData, makers)
        }

        /** Little-endian 16-bit value, as Bluetooth sends them. */
        private fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
    }
}
