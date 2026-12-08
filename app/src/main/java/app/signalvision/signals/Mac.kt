package app.signalvision.signals

/** Helpers for MAC addresses (Wi-Fi BSSIDs and Bluetooth addresses). */
object Mac {
    private val separators = Regex("[:\\-. ]")
    private val hex12 = Regex("[0-9A-F]{12}")

    /** "aa-bb-cc-dd-ee-ff", "AABB.CCDD.EEFF"... → "AA:BB:CC:DD:EE:FF", or null if it isn't a MAC. */
    fun normalize(raw: String): String? {
        val hex = raw.replace(separators, "").uppercase()
        if (!hex12.matches(hex)) return null
        return hex.chunked(2).joinToString(":")
    }

    /** The 12 hex digits of a MAC, upper case, without separators. */
    fun hexDigits(mac: String): String = mac.replace(separators, "").uppercase()

    /**
     * True when the "locally administered" bit is set: the address was made up by the device
     * (randomised phone MACs, hotspots, extra interfaces), so its prefix says nothing about the maker.
     */
    fun isLocallyAdministered(mac: String): Boolean {
        val first = hexDigits(mac).take(2).toIntOrNull(16) ?: return false
        return first and 0x02 != 0
    }
}
