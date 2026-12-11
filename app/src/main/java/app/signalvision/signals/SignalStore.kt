package app.signalvision.signals

import kotlin.math.abs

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
    val addressIsPublic: Boolean? = null,
    /** Bluetooth only: the parsed advertisement, for [DeviceIdentifier]. */
    val advert: Advert? = null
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
    val customName: String? = null,
    /** Bluetooth: what its advertisement says it is ([DeviceIdentifier]). */
    val identity: Identity? = null,
    /** How many times it changed its private address while the app kept following it. */
    val addressChanges: Int = 0
)

/**
 * Collects sightings from the Wi-Fi and Bluetooth scanners, smooths signal strength, keeps a short
 * history for the hot/cold finder and forgets sources that disappear. Kept in memory only.
 * Thread-safe: scanners report from their own threads.
 *
 * Bluetooth devices with private addresses switch to a new random address every so often. When a new
 * one appears just as one that sends the same kind of advertisement goes quiet, at about the same
 * strength, and nothing else fits, it's taken to be the same device: it keeps the first id (so your
 * name for it, the finder and Locate stay on it) and only its [SignalSource.address] changes.
 */
class SignalStore(private val vendors: VendorDb, private val makers: Makers = Makers.EMPTY) {

    private class Entry(val kind: SignalKind, var address: String, firstSeenMs: Long) {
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
        var identity: Identity? = null

        /** Every advertisement fingerprint it has sent (devices take turns sending different messages). */
        val fingerprints = HashSet<String>()

        /** May be a device that just changed its address ([SignalStore] class comment). */
        var mayRotate = false
        var addressChanges = 0
    }

    private val entries = LinkedHashMap<String, Entry>()

    /** Ids of addresses that turned out to be a device already known under another id. */
    private val aliases = HashMap<String, String>()

    /** New Bluetooth devices waiting to be checked against ones that just went quiet. */
    private val pending = LinkedHashSet<String>()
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
        val direct = idOf(o.kind, address)
        val id = aliases[direct] ?: direct
        val isNew = id !in entries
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
        if (o.kind == SignalKind.BLE) {
            DeviceIdentifier.identify(o.advert, makers)?.let { found ->
                e.fingerprints += found.fingerprint
                if (e.identity.let { it == null || found.specificity >= it.specificity }) e.identity = found
            }
            // Public addresses never change; with no word from the phone (before Android 15), any might.
            e.mayRotate = o.addressIsPublic != true
            if (isNew && e.mayRotate) pending += id
        }
        if (pending.isNotEmpty()) linkPending(o.timeMs)
        return true
    }

    /** The id a sighting is filed under: its own, or that of the device it was found to be. */
    @Synchronized
    fun idFor(o: Observation): String? {
        val direct = idOf(o.kind, Mac.normalize(o.address) ?: return null)
        return aliases[direct] ?: direct
    }

    /**
     * Joins each new Bluetooth device that has been around for [LINK_CONFIRM_MS] to the one it replaced,
     * if exactly one fits: it went quiet as the new one started (within [LINK_MAX_GAP_MS]) and stayed quiet,
     * sent a fingerprint the new one also sent, was heard at a similar strength ([LINK_MAX_RSSI_DB]) and
     * not at the edge of range ([LINK_MIN_RSSI], where devices come and go anyway), and no other newcomer
     * fits it too.
     */
    private fun linkPending(nowMs: Long) {
        val ready = pending.filter { id -> entries[id]?.let { nowMs - it.firstSeenMs >= LINK_CONFIRM_MS } ?: true }
        if (ready.isEmpty()) return
        pending.removeAll(ready.toSet())
        val newcomers = ready.mapNotNull { id -> entries[id]?.let { id to it } }
        for ((newId, b) in newcomers) {
            if (newId !in entries) continue
            val olds = candidatesFor(newId, b)
            if (olds.size != 1) continue
            val (oldId, a) = olds.single()
            // Another newcomer that fits the same old device makes it a guess.
            val rivals = (newcomers.map { it.first } + pending).count { other ->
                other != newId && entries[other]?.let { o -> candidatesFor(other, o).any { it.first == oldId } } == true
            }
            if (rivals > 0) continue
            merge(oldId, a, newId, b)
        }
    }

    private fun candidatesFor(newId: String, b: Entry): List<Pair<String, Entry>> {
        if (b.fingerprints.isEmpty() || b.smoothed.isNaN()) return emptyList()
        return entries.filter { (id, a) ->
            id != newId && a.kind == SignalKind.BLE && a.mayRotate && !a.smoothed.isNaN() &&
                a.lastSeenMs <= b.firstSeenMs + LINK_OVERLAP_MS &&
                b.firstSeenMs - a.lastSeenMs <= LINK_MAX_GAP_MS &&
                a.smoothed >= LINK_MIN_RSSI &&
                abs(a.smoothed - b.smoothed) <= LINK_MAX_RSSI_DB &&
                a.fingerprints.any { it in b.fingerprints }
        }.map { it.key to it.value }
    }

    /** [b] (new address) is [a] (old one): keep [a]'s id and history, take [b]'s address and readings. */
    private fun merge(oldId: String, a: Entry, newId: String, b: Entry) {
        a.address = b.address
        for (s in b.history) {
            a.smoothed += (s.rssi - a.smoothed) * BLE_SMOOTHING
            a.history.addLast(s)
        }
        while (a.history.isNotEmpty() && a.history.first().timeMs < b.lastSeenMs - HISTORY_MS) a.history.removeFirst()
        a.rssi = b.rssi
        a.lastSeenMs = maxOf(a.lastSeenMs, b.lastSeenMs)
        b.txPower?.let { a.txPower = it }
        a.privateAddress = b.privateAddress
        a.fingerprints += b.fingerprints
        b.identity?.let { found -> if (a.identity.let { it == null || found.specificity >= it.specificity }) a.identity = found }
        val name = b.name ?: a.name
        val vendor = b.vendor ?: a.vendor
        if (name != a.name || vendor != a.vendor) {
            a.name = name
            a.vendor = vendor
            a.assessment = CameraHeuristics.assess(name, vendor)
        }
        a.addressChanges++
        entries.remove(newId)
        aliases[newId] = oldId
    }

    /** Adds sightings; returns the ones that counted. */
    fun addAll(observations: Iterable<Observation>): List<Observation> = observations.filter(::add)

    /** Current sources, strongest signal first. Drops ones not seen for a while. */
    @Synchronized
    fun snapshot(nowMs: Long): List<SignalSource> {
        entries.values.removeAll { nowMs - it.lastSeenMs > staleAfter(it.kind) }
        aliases.values.retainAll(entries.keys)
        pending.retainAll(entries.keys)
        if (pending.isNotEmpty()) linkPending(nowMs)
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
        connected = e.kind == SignalKind.WIFI && e.address == connectedAddress,
        identity = e.identity,
        addressChanges = e.addressChanges
    )

    /** The latest reading of one source, or null. */
    @Synchronized
    fun latest(id: String): RssiSample? = entries[id]?.history?.lastOrNull()

    /** Recent signal strength samples (last minute) for one source. */
    @Synchronized
    fun history(id: String): List<RssiSample> = entries[id]?.history?.toList().orEmpty()

    @Synchronized
    fun clear() {
        entries.clear()
        aliases.clear()
        pending.clear()
    }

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

        /** How long a new Bluetooth device is watched before deciding whether it's a known one under a new address. */
        const val LINK_CONFIRM_MS = 2_500L

        /** The old address must have gone quiet at most this long before the new one appeared... */
        const val LINK_MAX_GAP_MS = 6_000L

        /** ...or this long after (scan results can arrive slightly out of order). */
        const val LINK_OVERLAP_MS = 1_000L

        const val LINK_MAX_RSSI_DB = 10f
        const val LINK_MIN_RSSI = -88f
    }
}
