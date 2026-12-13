package app.signalvision.signals

/** One information element from a Wi-Fi beacon or probe response: id, extension id (for id 255), body. */
class WifiElement(val id: Int, val idExt: Int, val bytes: ByteArray)

/** What a Wi-Fi scan result carries besides name and strength, as the scanner reads it from Android. */
class WifiRaw(
    /** Android's capability string, e.g. "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]". */
    val capabilities: String?,
    val widthMhz: Int? = null,
    /** 4 (802.11n) to 7 (802.11be); null if unknown or older. */
    val wifiGeneration: Int? = null,
    val rttResponder: Boolean = false,
    val passpoint: Boolean = false,
    val elements: List<WifiElement> = emptyList()
)

/** Device information a router (or camera, printer, TV...) puts in its beacons for WPS push-button setup. */
data class WpsDevice(
    val deviceName: String?,
    val manufacturer: String?,
    val modelName: String?,
    val modelNumber: String?,
    /** WPS primary device category: 4 camera, 6 router/access point, 3 printer, 7 display... */
    val category: Int?
) {
    /** "Huawei HG8145V5", or whatever part is known. */
    val model: String?
        get() {
            val m = listOfNotNull(modelName, modelNumber?.takeUnless { modelName?.contains(it, ignoreCase = true) == true })
                .joinToString(" ")
                .ifBlank { null }
            val maker = manufacturer?.takeUnless { m?.contains(it, ignoreCase = true) == true }
            return listOfNotNull(maker, m).joinToString(" ").ifBlank { null } ?: deviceName
        }

    val categoryName: String?
        get() = when (category) {
            1 -> "Computer"
            2 -> "Input device"
            3 -> "Printer or scanner"
            4 -> "Camera"
            5 -> "Storage"
            6 -> "Router or access point"
            7 -> "Display"
            8 -> "Media device"
            9 -> "Game console"
            10 -> "Phone"
            11 -> "Audio device"
            else -> null
        }

    companion object {
        const val CATEGORY_CAMERA = 4
    }
}

/** Everything the app can tell about a Wi-Fi network from its scan result. */
data class NetworkDetails(
    /** "WPA2", "WPA3", "WPA2/WPA3", "WPA2-Enterprise", "Open", "WEP"... */
    val security: String?,
    /** Push-button setup (WPS) is on. */
    val wps: Boolean,
    val wpsDevice: WpsDevice?,
    /** Two-letter country the router is set to. */
    val country: String?,
    /** Devices connected right now, if the router says (BSS Load). */
    val stations: Int?,
    /** How busy the channel is, 0-100 %, if the router says. */
    val channelBusyPercent: Int?,
    /** Spatial streams (antennas used at once) it supports. */
    val streams: Int?,
    /** "Wi-Fi 6E", "Wi-Fi 5"... */
    val generation: String?,
    val widthMhz: Int?,
    val channel: Int?,
    /** A hidden network that blanks its name but keeps its length: how many characters the real name has. */
    val hiddenNameLength: Int?,
    /** Makers of the chips or software, from vendor-specific elements (Broadcom, Apple, Qualcomm...). */
    val vendorTags: List<String>,
    /** Answers Wi-Fi round-trip-time distance pings. */
    val rttResponder: Boolean,
    val passpoint: Boolean
) {
    companion object {
        private const val EID_SSID = 0
        private const val EID_COUNTRY = 7
        private const val EID_BSS_LOAD = 11
        private const val EID_HT_CAP = 45
        private const val EID_VHT_CAP = 191
        private const val EID_VENDOR = 221

        // WPS attributes (hostap src/wps/wps_defs.h): 2-byte big-endian type and length, then the value.
        private const val WPS_DEV_NAME = 0x1011
        private const val WPS_MANUFACTURER = 0x1021
        private const val WPS_MODEL_NAME = 0x1023
        private const val WPS_MODEL_NUMBER = 0x1024
        private const val WPS_PRIMARY_DEV_TYPE = 0x1054

        /** Vendor element OUIs that belong to Wi-Fi standards bodies rather than to whoever made the device. */
        private val standardOuis = setOf("0050F2", "506F9A")

        fun parse(raw: WifiRaw?, frequencyMhz: Int?, makers: MacMakers = MacMakers.EMPTY): NetworkDetails? {
            if (raw == null) return null
            var hiddenLength: Int? = null
            var country: String? = null
            var stations: Int? = null
            var busy: Int? = null
            var htStreams = 0
            var vhtStreams = 0
            var wpsDevice: WpsDevice? = null
            val vendors = LinkedHashSet<String>()
            for (e in raw.elements) {
                val b = e.bytes
                when (e.id) {
                    EID_SSID -> if (b.isNotEmpty() && b.all { it.toInt() == 0 }) hiddenLength = b.size

                    EID_COUNTRY -> if (b.size >= 2) {
                        val cc = String(b, 0, 2, Charsets.US_ASCII)
                        if (cc.all { it in 'A'..'Z' }) country = cc
                    }

                    // IEEE 802.11 BSS Load: station count (2 bytes, little-endian), channel utilisation (1 byte, of 255),
                    // available admission capacity (2 bytes).
                    EID_BSS_LOAD -> if (b.size >= 3) {
                        stations = (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)
                        busy = ((b[2].toInt() and 0xFF) * 100 + 127) / 255
                    }

                    // HT capabilities: info (2), A-MPDU (1), then the RX MCS bitmask: one byte per stream, 4 streams.
                    EID_HT_CAP -> if (b.size >= 7) htStreams = (3..6).count { b[it].toInt() != 0 }

                    // VHT capabilities: info (4), then the RX MCS map: 2 bits per stream (8), 3 = not supported.
                    EID_VHT_CAP -> if (b.size >= 6) {
                        val map = (b[4].toInt() and 0xFF) or ((b[5].toInt() and 0xFF) shl 8)
                        vhtStreams = (1..8).lastOrNull { ss -> (map shr (2 * (ss - 1))) and 0x3 != 0x3 } ?: 0
                    }

                    EID_VENDOR -> if (b.size >= 4) {
                        val oui = "%02X%02X%02X".format(b[0], b[1], b[2])
                        if (oui == "0050F2" && (b[3].toInt() and 0xFF) == 0x04) {
                            wpsDevice = parseWps(b.copyOfRange(4, b.size)) ?: wpsDevice
                        } else if (oui !in standardOuis) {
                            makers.name("${oui}000000")?.let { vendors += it }
                        }
                    }
                }
            }
            val caps = raw.capabilities.orEmpty()
            return NetworkDetails(
                security = security(caps),
                wps = "[WPS" in caps || wpsDevice != null,
                wpsDevice = wpsDevice,
                country = country,
                stations = stations,
                channelBusyPercent = busy,
                streams = maxOf(htStreams, vhtStreams).takeIf { it > 0 },
                generation = generation(raw.wifiGeneration, frequencyMhz),
                widthMhz = raw.widthMhz,
                channel = channel(frequencyMhz),
                hiddenNameLength = hiddenLength,
                vendorTags = vendors.toList(),
                rttResponder = raw.rttResponder,
                passpoint = raw.passpoint
            )
        }

        /** Reads Android's capability string ("[RSN-PSK+SAE-CCMP][ESS]"). */
        fun security(caps: String): String? {
            if (caps.isBlank()) return null
            val c = caps.uppercase()
            val rsn = "[RSN" in c || "[WPA2" in c
            return when {
                "EAP_SUITE_B_192" in c -> "WPA3-Enterprise 192-bit"
                "EAP" in c -> if (rsn) "WPA2-Enterprise" else "WPA-Enterprise"
                "OWE" in c -> "Enhanced Open (encrypted, no password)"
                "SAE" in c && "PSK" in c -> "WPA2/WPA3"
                "SAE" in c -> "WPA3"
                "PSK" in c && rsn && "[WPA-" in c -> "WPA/WPA2"
                "PSK" in c && rsn -> "WPA2"
                "PSK" in c -> "WPA (old)"
                "WEP" in c -> "WEP (easily cracked)"
                else -> "Open (no password)"
            }
        }

        private fun generation(gen: Int?, mhz: Int?): String? = when (gen) {
            4 -> "Wi-Fi 4"
            5 -> "Wi-Fi 5"
            6 -> if ((mhz ?: 0) >= 5925) "Wi-Fi 6E" else "Wi-Fi 6"
            7 -> "Wi-Fi 7"
            else -> null
        }

        fun channel(mhz: Int?): Int? = when (mhz) {
            null -> null
            2484 -> 14
            in 2412..2472 -> (mhz - 2407) / 5
            in 5160..5885 -> (mhz - 5000) / 5
            in 5955..7115 -> (mhz - 5950) / 5
            else -> null
        }

        /** WPS attributes: 2-byte big-endian type, 2-byte big-endian length, value (hostap wps_attr_parse.c). */
        fun parseWps(b: ByteArray): WpsDevice? {
            var name: String? = null
            var maker: String? = null
            var model: String? = null
            var number: String? = null
            var category: Int? = null
            var i = 0
            while (i + 4 <= b.size) {
                val type = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
                val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
                val start = i + 4
                if (start + len > b.size) break
                fun text() = clean(String(b, start, len, Charsets.UTF_8))
                when (type) {
                    WPS_DEV_NAME -> name = text()
                    WPS_MANUFACTURER -> maker = text()
                    WPS_MODEL_NAME -> model = text()
                    WPS_MODEL_NUMBER -> number = text()
                    WPS_PRIMARY_DEV_TYPE -> if (len >= 2) category = ((b[start].toInt() and 0xFF) shl 8) or (b[start + 1].toInt() and 0xFF)
                }
                i = start + len
            }
            if (name == null && maker == null && model == null && number == null && category == null) return null
            return WpsDevice(name, maker, model, number, category)
        }

        /** Printable text, without padding and filler values some firmware leaves in ("0", "123456", "N/A"). */
        private fun clean(s: String): String? {
            val t = s.filter { !it.isISOControl() }.trim()
            if (t.isEmpty() || t.length > 64) return null
            if (t.all { it == '0' } || t == "123456" || t == "12345678" || t.equals("N/A", true) || t == "-") return null
            return t
        }
    }
}
