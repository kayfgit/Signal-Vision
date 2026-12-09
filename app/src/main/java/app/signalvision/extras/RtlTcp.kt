package app.signalvision.extras

/**
 * The rtl_tcp protocol, as served by the "SDR driver" Android app (or rtl_tcp on a computer):
 * the server sends a 12-byte header, then a stream of unsigned 8-bit I/Q pairs; the client sends
 * 5-byte commands (1 byte command, 4 bytes big-endian parameter).
 */
object RtlTcp {
    const val SET_FREQUENCY = 0x01
    const val SET_SAMPLE_RATE = 0x02
    const val SET_GAIN_MODE = 0x03 // 0 = automatic, 1 = manual
    const val SET_GAIN = 0x04 // tenths of a dB
    const val SET_AGC_MODE = 0x08

    const val DEFAULT_PORT = 1234
    const val HEADER_SIZE = 12

    /** The tuner the dongle reports, e.g. R820T. */
    data class Header(val tuner: String, val gainSteps: Int)

    fun command(cmd: Int, param: Int): ByteArray = byteArrayOf(
        cmd.toByte(),
        (param ushr 24).toByte(),
        (param ushr 16).toByte(),
        (param ushr 8).toByte(),
        param.toByte()
    )

    /** Parses the server's greeting, or null if it isn't an rtl_tcp server. */
    fun parseHeader(b: ByteArray): Header? {
        if (b.size < HEADER_SIZE || String(b, 0, 4, Charsets.US_ASCII) != "RTL0") return null
        val tuner = int(b, 4)
        val gains = int(b, 8)
        val name = when (tuner) {
            1 -> "E4000"
            2 -> "FC0012"
            3 -> "FC0013"
            4 -> "FC2580"
            5 -> "R820T"
            6 -> "R828D"
            else -> "unknown tuner"
        }
        return Header(name, gains)
    }

    /**
     * The intent URI that asks the "SDR driver" app (marto.rtl_tcp_andro) to open the USB dongle and
     * start serving it on this phone.
     */
    fun driverUri(port: Int, frequencyHz: Long, sampleRate: Int) = "iqsrc://-a 127.0.0.1 -p $port -n 1 -f $frequencyHz -s $sampleRate"

    const val DRIVER_PACKAGE = "marto.rtl_tcp_andro"

    private fun int(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
        ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
}
