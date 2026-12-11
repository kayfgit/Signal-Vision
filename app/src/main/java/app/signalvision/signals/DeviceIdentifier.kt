package app.signalvision.signals

/** Who made a Bluetooth device, by the company ID in its advertisement (`assets/bt_makers.tsv`). */
class Makers(private val byId: Map<Int, String>) {
    fun name(companyId: Int): String? = byId[companyId]

    val size get() = byId.size

    companion object {
        val EMPTY = Makers(emptyMap())

        /** Parses `id(hex)<TAB>maker` lines; `#` lines are comments. */
        fun parse(text: String): Makers {
            val map = HashMap<Int, String>()
            text.lineSequence().forEach { line ->
                if (line.isBlank() || line.startsWith("#")) return@forEach
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEach
                val id = line.substring(0, tab).toIntOrNull(16) ?: return@forEach
                map[id] = line.substring(tab + 1).trim()
            }
            return Makers(map)
        }
    }
}

enum class DeviceType { PHONE, COMPUTER, WATCH, EARBUDS, HEADPHONES, SPEAKER, TV, TRACKER, BEACON, INPUT, HEALTH, OTHER }

/**
 * What a Bluetooth device says it is, read from its advertisement.
 * @property label shown when it broadcasts no name, e.g. "AirPods Pro", "AirTag", "Samsung watch".
 * @property maker who made it, if known.
 * @property fingerprint the parts of its advertisement that stay the same when it changes its private address
 * (the kind of message, the model, which fields it sends and how long they are), for [SignalStore] to tell it's
 * the same device under a new address. Many devices of the same model share a fingerprint.
 */
data class Identity(val label: String, val type: DeviceType?, val maker: String?, val fingerprint: String, val specificity: Int) {
    companion object {
        /** A model or a tracker kind ("AirPods Pro", "AirTag", "Tile tracker"). */
        const val MODEL = 3

        /** A kind of device from its appearance ("Garmin watch"). */
        const val KIND = 2

        /** Only who made it ("Apple device", "Samsung device"). */
        const val MAKER = 1
    }
}

/**
 * Reads Bluetooth advertisements for clues to what a device is. Only what's actually broadcast:
 * - Apple's Continuity messages (company 0x004C): AirPods and Beats models in "proximity pairing" messages,
 *   AirTag and other Find My devices away from their owner, Apple Watch "magic switch" messages
 *   (formats: furiousMAC/continuity; AirPods models: OpenPods; Find My status byte: AirGuard).
 * - Trackers by their service UUID: Samsung SmartTag, Tile, Chipolo, Pebblebee, Google's Find Hub network
 *   (from AirGuard), and Google Fast Pair accessories.
 * - The Bluetooth "appearance" field (phone, watch, earbuds...), then the maker from the company ID.
 */
object DeviceIdentifier {
    const val APPLE = 0x004C

    private const val UUID_SMARTTAG = 0xFD5A
    private const val UUID_TILE = 0xFEED
    private const val UUID_CHIPOLO = 0xFE33
    private const val UUID_PEBBLEBEE = 0xFA25
    private const val UUID_EDDYSTONE = 0xFEAA
    private const val UUID_FAST_PAIR = 0xFE2C

    /** Proximity pairing model (bytes 1-2 of the 0x07 message, in packet order) from OpenPods' table. */
    private val appleAudio = mapOf(
        0x0220 to ("AirPods" to DeviceType.EARBUDS),
        0x0F20 to ("AirPods (2nd gen)" to DeviceType.EARBUDS),
        0x1320 to ("AirPods (3rd gen)" to DeviceType.EARBUDS),
        0x0E20 to ("AirPods Pro" to DeviceType.EARBUDS),
        0x1420 to ("AirPods Pro 2" to DeviceType.EARBUDS),
        0x2420 to ("AirPods Pro 2" to DeviceType.EARBUDS),
        0x2720 to ("AirPods Pro 3" to DeviceType.EARBUDS),
        0x0A20 to ("AirPods Max" to DeviceType.HEADPHONES),
        0x0520 to ("BeatsX" to DeviceType.EARBUDS),
        0x1020 to ("Beats Flex" to DeviceType.EARBUDS),
        0x0620 to ("Beats Solo3" to DeviceType.HEADPHONES),
        0x0920 to ("Beats Studio3" to DeviceType.HEADPHONES),
        0x0320 to ("Powerbeats3" to DeviceType.EARBUDS),
        0x0B20 to ("Powerbeats Pro" to DeviceType.EARBUDS)
    )

    fun identify(a: Advert?, makers: Makers): Identity? {
        if (a == null) return null
        val fingerprint = fingerprint(a)
        val maker = a.manufacturerData.keys.firstNotNullOfOrNull(makers::name)
        fun id(label: String, type: DeviceType?, by: String? = maker, specificity: Int = Identity.MODEL) =
            Identity(label, type, by, fingerprint, specificity)

        a.manufacturerData[APPLE]?.let { apple(it) }?.let { (label, type) ->
            return id(label, type, "Apple", if (type == null) Identity.MAKER else Identity.MODEL)
        }

        if (UUID_SMARTTAG in a.serviceData) return id("Samsung SmartTag", DeviceType.TRACKER, "Samsung")
        if (UUID_TILE in a.serviceData || UUID_TILE in a.serviceUuids) return id("Tile tracker", DeviceType.TRACKER, "Tile")
        if (UUID_CHIPOLO in a.serviceData || UUID_CHIPOLO in a.serviceUuids) return id("Chipolo tracker", DeviceType.TRACKER, "Chipolo")
        if (UUID_PEBBLEBEE in a.serviceData || UUID_PEBBLEBEE in a.serviceUuids) {
            return id("Pebblebee tracker", DeviceType.TRACKER, "Pebblebee")
        }
        a.serviceData[UUID_EDDYSTONE]?.firstOrNull()?.let { frame ->
            return when (frame.toInt() and 0xFF) {
                // Find Hub (Find My Device network) frames; the flags tell a phone from a tag (AirGuard).
                0x40, 0x41 -> if (a.flags == 0x02) {
                    id("Android phone", DeviceType.PHONE, maker)
                } else {
                    id("Find Hub tracker", DeviceType.TRACKER, maker)
                }

                else -> id("Eddystone beacon", DeviceType.BEACON, maker, Identity.KIND)
            }
        }
        if (UUID_FAST_PAIR in a.serviceData) {
            return id(appearanceLabel(a.appearance, maker) ?: "Fast Pair accessory", appearanceType(a.appearance), maker, Identity.KIND)
        }

        appearanceLabel(a.appearance, maker)?.let { return id(it, appearanceType(a.appearance), maker, Identity.KIND) }
        if (maker != null) return id("$maker device", null, maker, Identity.MAKER)
        return null
    }

    /** The most telling message in Apple's manufacturer data (a list of type-length-payload messages). */
    private fun apple(data: ByteArray): Pair<String, DeviceType?>? {
        var best: Pair<String, DeviceType?>? = null
        var bestRank = Int.MAX_VALUE
        fun offer(rank: Int, v: Pair<String, DeviceType?>) {
            if (rank < bestRank) {
                bestRank = rank
                best = v
            }
        }
        forEachMessage(data) { type, p ->
            when (type) {
                0x07 -> if (p.size >= 3) {
                    val model = ((p[1].toInt() and 0xFF) shl 8) or (p[2].toInt() and 0xFF)
                    offer(0, appleAudio[model] ?: ("AirPods or Beats" to DeviceType.EARBUDS))
                }

                // Find My, full form (sent away from the owner): bits 3-4 of the status byte give the kind.
                0x12 -> if (p.size == 0x19) {
                    when (p[0].toInt() and 0x18) {
                        0x10 -> offer(1, "AirTag" to DeviceType.TRACKER)
                        0x18 -> offer(1, "AirPods" to DeviceType.EARBUDS)
                        0x08 -> offer(1, "Find My tracker" to DeviceType.TRACKER)
                        else -> offer(4, "Apple device" to null)
                    }
                } else {
                    offer(3, "Find My device" to null)
                }

                0x0B -> offer(2, "Apple Watch" to DeviceType.WATCH)

                0x09 -> offer(2, "AirPlay speaker or TV" to DeviceType.TV)

                0x06 -> offer(2, "HomeKit accessory" to DeviceType.OTHER)

                0x02 -> offer(3, "iBeacon" to DeviceType.BEACON)

                else -> offer(5, "Apple device" to null)
            }
        }
        return best
    }

    private inline fun forEachMessage(data: ByteArray, f: (type: Int, payload: ByteArray) -> Unit) {
        var i = 0
        while (i + 1 < data.size) {
            val type = data[i].toInt() and 0xFF
            val len = data[i + 1].toInt() and 0xFF
            val end = minOf(data.size, i + 2 + len)
            f(type, data.copyOfRange(i + 2, end))
            i += 2 + len
        }
    }

    private fun appleMessageShape(data: ByteArray): String {
        val parts = ArrayList<String>()
        forEachMessage(data) { type, p ->
            parts += when (type) {
                0x07 -> "07:${p.size}:" + (if (p.size >= 3) "%02X%02X".format(p[1], p[2]) else "")
                0x12 -> "12:${p.size}:" + (if (p.isNotEmpty()) "%02X".format(p[0].toInt() and 0x18) else "")
                else -> "%02X:%d".format(type, p.size)
            }
        }
        return parts.joinToString(",")
    }

    /** See [Identity.fingerprint]. Leaves out bytes that change with the address (keys, counters, encrypted parts). */
    fun fingerprint(a: Advert): String = buildString {
        append("f=").append(a.flags ?: "-")
        append(";tx=").append(a.txPower ?: "-")
        append(";ap=").append(a.appearance ?: "-")
        append(";n=").append(a.name ?: "-")
        append(";u=").append(a.serviceUuids.sorted().joinToString(",") { "%04X".format(it) })
        append(";sd=").append(a.serviceData.entries.sortedBy { it.key }.joinToString(",") { "%04X:%d".format(it.key, it.value.size) })
        append(";m=").append(
            a.manufacturerData.entries.sortedBy { it.key }.joinToString(",") { (id, d) ->
                if (id == APPLE) "004C[${appleMessageShape(d)}]" else "%04X:%d".format(id, d.size)
            }
        )
    }

    /** Bluetooth appearance categories (the top 10 bits of the value), Assigned Numbers 2.6. */
    private fun appearanceCategory(appearance: Int?): Int? = appearance?.let { it shr 6 }

    private fun appearanceType(appearance: Int?): DeviceType? = when (appearanceCategory(appearance)) {
        0x001 -> DeviceType.PHONE
        0x002 -> DeviceType.COMPUTER
        0x003 -> DeviceType.WATCH
        0x008, 0x009 -> DeviceType.TRACKER
        0x00F -> DeviceType.INPUT
        0x00C, 0x00D, 0x00E, 0x010, 0x029, 0x031, 0x032 -> DeviceType.HEALTH
        0x021 -> DeviceType.SPEAKER
        0x025 -> if ((appearance ?: 0) and 0x3F == 0x01) DeviceType.EARBUDS else DeviceType.HEADPHONES
        0x005, 0x028 -> DeviceType.TV
        null -> null
        else -> DeviceType.OTHER
    }

    private fun appearanceLabel(appearance: Int?, maker: String?): String? {
        val what = when (appearanceCategory(appearance)) {
            0x001 -> "phone"

            0x002 -> "computer"

            0x003 -> "watch"

            0x008 -> "tag"

            0x009 -> "key finder"

            0x00A -> "media player"

            0x00C -> "thermometer"

            0x00D -> "heart rate sensor"

            0x00E -> "blood pressure monitor"

            0x00F -> when ((appearance ?: 0) and 0x3F) {
                0x01 -> "keyboard"
                0x02 -> "mouse"
                0x03, 0x04 -> "game controller"
                else -> "input device"
            }

            0x010 -> "glucose meter"

            0x011 -> "running sensor"

            0x012 -> "cycling sensor"

            0x021 -> "speaker"

            0x025 -> when ((appearance ?: 0) and 0x3F) {
                0x01 -> "earbuds"
                0x02 -> "headset"
                0x03 -> "headphones"
                else -> "headphones"
            }

            0x029 -> "hearing aid"

            0x031 -> "pulse oximeter"

            0x032 -> "scale"

            else -> null
        } ?: return null
        return if (maker != null) "$maker $what" else what.replaceFirstChar { it.uppercase() }
    }
}
