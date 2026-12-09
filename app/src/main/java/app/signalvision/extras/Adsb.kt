package app.signalvision.extras

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor

/** A decoded 112-bit ADS-B (Mode S DF17/18) message. Only the parts the aircraft list needs. */
sealed interface AdsbMessage {
    val icao: Int

    data class Identification(override val icao: Int, val callsign: String) : AdsbMessage

    /** Airborne position: altitude in feet (null if not given) and the CPR-encoded position. */
    data class Position(override val icao: Int, val altitudeFt: Int?, val odd: Boolean, val latCpr: Int, val lonCpr: Int) : AdsbMessage

    /** Another DF17 type this app doesn't decode (velocity, status…). */
    data class Other(override val icao: Int, val typeCode: Int) : AdsbMessage
}

/**
 * ADS-B decoding: aircraft broadcast their identity and position on 1090 MHz in the clear. Follows
 * "The 1090 Megahertz Riddle" (Junzi Sun): CRC-24 check, callsign, barometric altitude and CPR
 * position decoding.
 */
object Adsb {
    private const val GENERATOR = 0x1FFF409L
    private const val CHARSET = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ##### ###############0123456789######"
    private const val CPR_SCALE = 131072.0 // 2^17

    fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

    /** CRC-24 remainder of the whole message: 0 when it's intact. */
    fun crcRemainder(msg: ByteArray): Int {
        var rem = 0L
        for (byte in msg) {
            for (bit in 7 downTo 0) {
                rem = (rem shl 1) or ((byte.toInt() shr bit) and 1).toLong()
                if (rem and 0x1000000L != 0L) rem = rem xor GENERATOR
            }
        }
        return rem.toInt()
    }

    /** Bits [from]..[from]+[count]−1 (1-based, MSB first, like the specs number them). */
    fun bits(msg: ByteArray, from: Int, count: Int): Long {
        var v = 0L
        for (i in from - 1 until from - 1 + count) v = (v shl 1) or ((msg[i / 8].toInt() shr (7 - i % 8)) and 1).toLong()
        return v
    }

    /** Decodes an intact 14-byte DF17/18 message, or null. */
    fun decode(msg: ByteArray): AdsbMessage? {
        if (msg.size != 14 || crcRemainder(msg) != 0) return null
        val df = bits(msg, 1, 5).toInt()
        if (df != 17 && df != 18) return null
        val icao = bits(msg, 9, 24).toInt()
        val tc = bits(msg, 33, 5).toInt()
        return when (tc) {
            in 1..4 -> {
                val cs = (0 until 8).map { CHARSET[bits(msg, 41 + it * 6, 6).toInt()] }.joinToString("").trim().trimEnd('#')
                AdsbMessage.Identification(icao, cs)
            }

            in 9..18 -> AdsbMessage.Position(
                icao,
                altitude(bits(msg, 41, 12).toInt()),
                bits(msg, 54, 1) == 1L,
                bits(msg, 55, 17).toInt(),
                bits(msg, 72, 17).toInt()
            )

            else -> AdsbMessage.Other(icao, tc)
        }
    }

    /** 12-bit altitude field → feet (25 ft steps when the Q bit is set; Gillham-coded 100 ft steps aren't decoded). */
    fun altitude(field: Int): Int? {
        if (field == 0) return null
        if (field and 0x10 == 0) return null
        val n = ((field and 0xFE0) shr 1) or (field and 0xF)
        return n * 25 - 1000
    }

    /** Number of longitude zones at a latitude (NL). */
    fun nl(lat: Double): Int {
        val a = abs(lat)
        if (a < 1e-9) return 59
        if (abs(a - 87.0) < 1e-9) return 2
        if (a > 87.0) return 1
        val nz = 15.0
        val t = 1 - (1 - cos(PI / (2 * nz))) / (cos(PI / 180 * a) * cos(PI / 180 * a))
        return floor(2 * PI / acos(t)).toInt()
    }

    private fun mod(a: Double, b: Double) = a - b * floor(a / b)

    /**
     * Global position from an even and an odd message (received within ~10 s). [newestOdd] says
     * which one is newer: its position is returned. Null if the pair straddles a zone boundary.
     */
    fun globalPosition(even: AdsbMessage.Position, odd: AdsbMessage.Position, newestOdd: Boolean): Pair<Double, Double>? {
        val latE = even.latCpr / CPR_SCALE
        val lonE = even.lonCpr / CPR_SCALE
        val latO = odd.latCpr / CPR_SCALE
        val lonO = odd.lonCpr / CPR_SCALE
        val j = floor(59 * latE - 60 * latO + 0.5)
        var le = 360.0 / 60 * (mod(j, 60.0) + latE)
        var lo = 360.0 / 59 * (mod(j, 59.0) + latO)
        if (le >= 270) le -= 360
        if (lo >= 270) lo -= 360
        if (nl(le) != nl(lo)) return null
        val lat = if (newestOdd) lo else le
        val nlLat = nl(lat)
        val ni = maxOf(if (newestOdd) nlLat - 1 else nlLat, 1)
        val m = floor(lonE * (nlLat - 1) - lonO * nlLat + 0.5)
        var lon = 360.0 / ni * (mod(m, ni.toDouble()) + if (newestOdd) lonO else lonE)
        if (lon >= 180) lon -= 360
        return lat to lon
    }

    /** Position from one message and a reference point within ~180 NM (e.g. the phone's location). */
    fun localPosition(p: AdsbMessage.Position, refLat: Double, refLon: Double): Pair<Double, Double> {
        val i = if (p.odd) 1 else 0
        val latCpr = p.latCpr / CPR_SCALE
        val lonCpr = p.lonCpr / CPR_SCALE
        val dLat = 360.0 / (60 - i)
        val j = floor(refLat / dLat) + floor(mod(refLat, dLat) / dLat - latCpr + 0.5)
        val lat = dLat * (j + latCpr)
        val dLon = 360.0 / maxOf(nl(lat) - i, 1)
        val m = floor(refLon / dLon) + floor(mod(refLon, dLon) / dLon - lonCpr + 0.5)
        return lat to dLon * (m + lonCpr)
    }
}
