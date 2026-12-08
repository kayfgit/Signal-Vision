package app.signalvision.signals

/** How strongly a vendor points to a camera. */
enum class VendorCategory {
    /** Mainly makes cameras (Hikvision, Dahua, Reolink...). */
    CAMERA,

    /** Makes cameras among many other things (TP-Link, Xiaomi, Tuya, Espressif...). */
    MIXED
}

data class Vendor(val name: String, val category: VendorCategory)

/**
 * Camera-related vendors by MAC prefix (IEEE registry: 24, 28 or 36 bits) and by Bluetooth company ID.
 * Built from `assets/vendors.tsv`, which `tools/gen_vendors.py` generates.
 */
class VendorDb(private val prefixes: Map<String, Vendor>, private val companies: Map<Int, Vendor>) {

    val prefixCount: Int get() = prefixes.size

    /** The vendor that registered this MAC's prefix, longest match first. Null for made-up (local) addresses. */
    fun byMac(mac: String): Vendor? {
        if (Mac.isLocallyAdministered(mac)) return null
        val hex = Mac.hexDigits(mac)
        if (hex.length != 12) return null
        return prefixes[hex.take(9)] ?: prefixes[hex.take(7)] ?: prefixes[hex.take(6)]
    }

    fun byCompanyId(id: Int): Vendor? = companies[id]

    companion object {
        val EMPTY = VendorDb(emptyMap(), emptyMap())

        /** Parses `type<TAB>key<TAB>vendor<TAB>category` lines; `#` lines are comments. */
        fun parse(text: String): VendorDb {
            val prefixes = HashMap<String, Vendor>()
            val companies = HashMap<Int, Vendor>()
            for (line in text.lineSequence()) {
                if (line.isBlank() || line.startsWith("#")) continue
                val cols = line.split('\t')
                if (cols.size < 4) continue
                val category = runCatching { VendorCategory.valueOf(cols[3].trim()) }.getOrNull() ?: continue
                val vendor = Vendor(cols[2].trim(), category)
                when (cols[0]) {
                    "oui" -> prefixes[cols[1].trim().uppercase()] = vendor
                    "bt" -> cols[1].trim().toIntOrNull(16)?.let { companies[it] = vendor }
                }
            }
            return VendorDb(prefixes, companies)
        }
    }
}
