package app.signalvision.signals

enum class SignalKind { WIFI, BLE }

/** One sighting of a Wi-Fi network or Bluetooth device. Times are milliseconds since boot. */
data class Observation(
    val kind: SignalKind,
    val address: String,
    val name: String?,
    val rssi: Int,
    val timeMs: Long,
    val frequencyMhz: Int? = null,
    /** Bluetooth manufacturer IDs in the advertisement. */
    val companyIds: List<Int> = emptyList(),
    /** Advertised transmit power (Bluetooth), dBm. */
    val txPower: Int? = null,
    /** Bluetooth only: false for random addresses, null when the phone can't tell. */
    val addressIsPublic: Boolean? = null
)

data class RssiSample(val timeMs: Long, val rssi: Int)

/** Everything known about one source, as shown in the list. */
data class SignalSource(
    val id: String,
    val kind: SignalKind,
    val address: String,
    val name: String?,
    val vendor: Vendor?,
    val assessment: Assessment,
    val rssi: Int,
    val smoothedRssi: Float,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val frequencyMhz: Int?,
    val txPower: Int?,
    /** Made-up address (randomised), so the maker can't be told from it. */
    val privateAddress: Boolean,
    /** The Wi-Fi network this phone is connected to. */
    val connected: Boolean = false,
    /** A name you gave it ([SignalNames]); shown instead of [name]. */
    val customName: String? = null
)

/**
 * Collects sightings from the Wi-Fi and Bluetooth scanners, smooths signal strength, keeps a short
 * history for the hot/cold finder and forgets sources that disappear. Kept in memory only.
 * Thread-safe: scanners report from their own threads.
 */
class SignalStore(private val vendors: VendorDb) {

    private class Entry(val kind: SignalKind, val address: String, firstSeenMs: Long) {
        var name: String? = null
        var vendor: Vendor? = null
        var assessment: Assessment = Assessment.NONE
        var rssi = 0
        var smoothed = Float.NaN
        val firstSeenMs = firstSeenMs
        var lastSeenMs = Long.MIN_VALUE
        var frequencyMhz: Int? = null
        var txPower: Int? = null
        var privateAddress = false
        val history = ArrayDeque<RssiSample>()
    }

    private val entries = LinkedHashMap<String, Entry>()
    private var connectedAddress: String? = null

    /** The BSSID of the Wi-Fi network the phone is connected to, or null. */
    @Synchronized
    fun setConnected(address: String?) {
        connectedAddress = address?.let(Mac::normalize)
    }

    /** Adds a sighting; returns false if it didn't count (bad address, or an old cached Wi-Fi result). */
    @Synchronized
    fun add(o: Observation): Boolean {
        val address = Mac.normalize(o.address) ?: return false
        val id = idOf(o.kind, address)
        val e = entries.getOrPut(id) { Entry(o.kind, address, o.timeMs) }
        // Wi-Fi results are cached by the system and re-read; only newer ones count.
        if (o.timeMs <= e.lastSeenMs) return false
        e.lastSeenMs = o.timeMs
        e.rssi = o.rssi
        val alpha = if (o.kind == SignalKind.WIFI) WIFI_SMOOTHING else BLE_SMOOTHING
        e.smoothed = if (e.smoothed.isNaN()) o.rssi.toFloat() else e.smoothed + (o.rssi - e.smoothed) * alpha
        e.history.addLast(RssiSample(o.timeMs, o.rssi))
        while (e.history.isNotEmpty() && e.history.first().timeMs < o.timeMs - HISTORY_MS) e.history.removeFirst()
        o.frequencyMhz?.let { e.frequencyMhz = it }
        o.txPower?.let { e.txPower = it }

        val name = o.name?.takeIf { it.isNotBlank() } ?: e.name
        val randomBle = o.kind == SignalKind.BLE && o.addressIsPublic == false
        e.privateAddress = randomBle || Mac.isLocallyAdministered(address)
        val macVendor = if (randomBle) null else vendors.byMac(address)
        val companyVendor = o.companyIds.firstNotNullOfOrNull { vendors.byCompanyId(it) }
        val vendor = listOfNotNull(macVendor, companyVendor).minByOrNull { it.category.ordinal } ?: e.vendor
        if (name != e.name || vendor != e.vendor || e.assessment === Assessment.NONE) {
            e.name = name
            e.vendor = vendor
            e.assessment = CameraHeuristics.assess(name, vendor)
        }
        return true
    }

    /** Adds sightings; returns the ones that counted. */
    fun addAll(observations: Iterable<Observation>): List<Observation> = observations.filter(::add)

    /** Current sources, strongest signal first. Drops ones not seen for a while. */
    @Synchronized
    fun snapshot(nowMs: Long): List<SignalSource> {
        entries.values.removeAll { nowMs - it.lastSeenMs > staleAfter(it.kind) }
        return entries.map { (id, e) -> toSource(id, e) }.sortedByDescending { it.smoothedRssi }
    }

    /** One source by id, or null if it isn't known (or was dropped). */
    @Synchronized
    fun source(id: String): SignalSource? = entries[id]?.let { toSource(id, it) }

    private fun toSource(id: String, e: Entry) = SignalSource(
        id = id,
        kind = e.kind,
        address = e.address,
        name = e.name,
        vendor = e.vendor,
        assessment = e.assessment,
        rssi = e.rssi,
        smoothedRssi = e.smoothed,
        firstSeenMs = e.firstSeenMs,
        lastSeenMs = e.lastSeenMs,
        frequencyMhz = e.frequencyMhz,
        txPower = e.txPower,
        privateAddress = e.privateAddress,
        connected = e.kind == SignalKind.WIFI && e.address == connectedAddress
    )

    /** The latest reading of one source, or null. */
    @Synchronized
    fun latest(id: String): RssiSample? = entries[id]?.history?.lastOrNull()

    /** Recent signal strength samples (last minute) for one source. */
    @Synchronized
    fun history(id: String): List<RssiSample> = entries[id]?.history?.toList().orEmpty()

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        const val BLE_SMOOTHING = 0.3f
        const val WIFI_SMOOTHING = 0.6f
        const val HISTORY_MS = 60_000L

        /** Bluetooth devices advertise several times a second, so 30 s of silence means gone. */
        const val BLE_STALE_MS = 30_000L

        /** Wi-Fi scans are limited to about one every 30 s, so allow a few missed scans. */
        const val WIFI_STALE_MS = 150_000L

        fun staleAfter(kind: SignalKind) = if (kind == SignalKind.WIFI) WIFI_STALE_MS else BLE_STALE_MS

        fun idOf(kind: SignalKind, address: String) = "${kind.name}:$address"
    }
}
