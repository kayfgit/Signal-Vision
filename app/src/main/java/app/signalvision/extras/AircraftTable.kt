package app.signalvision.extras

/** An aircraft heard recently. */
data class Aircraft(
    val icao: Int,
    val callsign: String?,
    val altitudeFt: Int?,
    val lat: Double?,
    val lon: Double?,
    val messages: Int,
    val lastSeenMs: Long
) {
    val icaoHex: String get() = "%06X".format(icao)
}

/**
 * Collects decoded ADS-B messages into a list of aircraft. Positions come from an even/odd pair heard
 * within 10 s (global decoding), or from one message and the phone's position (local decoding).
 */
class AircraftTable(private val forgetAfterMs: Long = 60_000L) {

    private class Entry(val icao: Int) {
        var callsign: String? = null
        var altitude: Int? = null
        var lat: Double? = null
        var lon: Double? = null
        var messages = 0
        var lastSeen = 0L
        var even: AdsbMessage.Position? = null
        var evenAt = 0L
        var odd: AdsbMessage.Position? = null
        var oddAt = 0L
    }

    private val entries = HashMap<Int, Entry>()

    @Synchronized
    fun add(msg: AdsbMessage, timeMs: Long, refLat: Double? = null, refLon: Double? = null) {
        val e = entries.getOrPut(msg.icao) { Entry(msg.icao) }
        e.messages++
        e.lastSeen = timeMs
        when (msg) {
            is AdsbMessage.Identification -> e.callsign = msg.callsign.ifBlank { null }

            is AdsbMessage.Position -> {
                msg.altitudeFt?.let { e.altitude = it }
                if (msg.odd) {
                    e.odd = msg
                    e.oddAt = timeMs
                } else {
                    e.even = msg
                    e.evenAt = timeMs
                }
                val ev = e.even
                val od = e.odd
                val pos = if (ev != null && od != null && kotlin.math.abs(e.evenAt - e.oddAt) <= PAIR_WINDOW_MS) {
                    Adsb.globalPosition(ev, od, newestOdd = msg.odd)
                } else {
                    null
                } ?: if (refLat != null && refLon != null) Adsb.localPosition(msg, refLat, refLon) else null
                if (pos != null) {
                    e.lat = pos.first
                    e.lon = pos.second
                }
            }

            is AdsbMessage.Other -> Unit
        }
    }

    /** Aircraft heard in the last minute, most recently heard first. */
    @Synchronized
    fun snapshot(nowMs: Long): List<Aircraft> {
        entries.values.removeAll { nowMs - it.lastSeen > forgetAfterMs }
        return entries.values.sortedByDescending { it.lastSeen }
            .map { Aircraft(it.icao, it.callsign, it.altitude, it.lat, it.lon, it.messages, it.lastSeen) }
    }

    @Synchronized
    fun clear() = entries.clear()

    private companion object {
        const val PAIR_WINDOW_MS = 10_000L
    }
}
