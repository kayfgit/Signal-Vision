package app.signalvision.extras

import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the SDR screen shows. */
enum class SdrMode { SPECTRUM, ADSB }

sealed interface SdrStatus {
    data object Idle : SdrStatus
    data object Connecting : SdrStatus
    data class Connected(val tuner: String) : SdrStatus
    data class Failed(val message: String) : SdrStatus
}

/** A spectrum to draw, in dB, with the tuned frequency in the middle. */
class SdrSpectrum(val centerHz: Long, val sampleRate: Int, val db: FloatArray)

/**
 * Talks to an rtl_tcp server: the "SDR driver" app on this phone (an RTL-SDR dongle on a USB-OTG
 * cable), or rtl_tcp on another computer. Only receives: an RTL-SDR can't transmit.
 *
 * In [SdrMode.SPECTRUM] it shows what's on the air around the tuned frequency (433 MHz remotes and
 * sensors, 868/915 MHz LoRa and ISM bursts…); in [SdrMode.ADSB] it decodes aircraft on 1090 MHz.
 */
class SdrClient {
    private val _status = MutableStateFlow<SdrStatus>(SdrStatus.Idle)
    val status: StateFlow<SdrStatus> = _status.asStateFlow()

    private val _spectrum = MutableStateFlow<SdrSpectrum?>(null)
    val spectrum: StateFlow<SdrSpectrum?> = _spectrum.asStateFlow()

    private val _aircraft = MutableStateFlow<List<Aircraft>>(emptyList())
    val aircraft: StateFlow<List<Aircraft>> = _aircraft.asStateFlow()

    private val _frames = MutableStateFlow(0)

    /** ADS-B frames that passed the CRC since connecting. */
    val frames: StateFlow<Int> = _frames.asStateFlow()

    @Volatile var refLat: Double? = null

    @Volatile var refLon: Double? = null

    @Volatile private var socket: Socket? = null

    @Volatile private var thread: Thread? = null

    @Volatile private var centerHz = 0L

    @Volatile private var sampleRate = 0

    val table = AircraftTable()

    fun connect(host: String, port: Int, mode: SdrMode, frequencyHz: Long) {
        disconnect()
        _status.value = SdrStatus.Connecting
        _frames.value = 0
        table.clear()
        _aircraft.value = emptyList()
        _spectrum.value = null
        centerHz = if (mode == SdrMode.ADSB) ADSB_HZ else frequencyHz
        sampleRate = if (mode == SdrMode.ADSB) ADSB_RATE else SPECTRUM_RATE
        thread = Thread({ run(host, port, mode) }, "rtl_tcp").apply {
            isDaemon = true
            start()
        }
    }

    fun tune(frequencyHz: Long) {
        centerHz = frequencyHz
        send(RtlTcp.command(RtlTcp.SET_FREQUENCY, frequencyHz.toInt()))
    }

    fun disconnect() {
        val t = thread
        thread = null
        runCatching { socket?.close() }
        socket = null
        t?.interrupt()
        if (_status.value !is SdrStatus.Failed) _status.value = SdrStatus.Idle
    }

    private fun send(bytes: ByteArray) {
        val s = socket ?: return
        Thread {
            try {
                synchronized(s) { s.getOutputStream().apply { write(bytes) }.flush() }
            } catch (_: IOException) {
            }
        }.start()
    }

    private fun run(host: String, port: Int, mode: SdrMode) {
        val me = Thread.currentThread()
        try {
            val s = Socket()
            socket = s
            s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            s.soTimeout = READ_TIMEOUT_MS
            val input = DataInputStream(s.getInputStream().buffered(1 shl 18))
            val headerBytes = ByteArray(RtlTcp.HEADER_SIZE)
            input.readFully(headerBytes)
            val header = RtlTcp.parseHeader(headerBytes) ?: throw IOException("That isn't an rtl_tcp server.")
            synchronized(s) {
                val out = s.getOutputStream()
                out.write(RtlTcp.command(RtlTcp.SET_SAMPLE_RATE, sampleRate))
                out.write(RtlTcp.command(RtlTcp.SET_FREQUENCY, centerHz.toInt()))
                out.write(RtlTcp.command(RtlTcp.SET_GAIN_MODE, 0)) // automatic gain
                out.write(RtlTcp.command(RtlTcp.SET_AGC_MODE, if (mode == SdrMode.ADSB) 0 else 1))
                out.flush()
            }
            _status.value = SdrStatus.Connected(header.tuner)

            val spectrum = IqSpectrum(FFT_SIZE)
            val demod = AdsbDemod { frame ->
                _frames.value++
                Adsb.decode(frame)?.let { table.add(it, System.currentTimeMillis(), refLat, refLon) }
            }
            val buf = ByteArray(CHUNK)
            var lastUi = 0L
            var tunedTo = centerHz
            while (thread === me) {
                input.readFully(buf)
                if (centerHz != tunedTo) {
                    tunedTo = centerHz
                    spectrum.reset()
                }
                val now = System.currentTimeMillis()
                if (mode == SdrMode.ADSB) demod.feed(buf)
                if (now - lastUi >= UI_INTERVAL_MS) {
                    lastUi = now
                    _spectrum.value = SdrSpectrum(tunedTo, sampleRate, spectrum.add(buf))
                    if (mode == SdrMode.ADSB) _aircraft.value = table.snapshot(now)
                }
            }
        } catch (e: IOException) {
            if (thread === me) {
                _status.value = SdrStatus.Failed(
                    when {
                        e is java.net.ConnectException -> "Nothing is serving rtl_tcp at $host:$port. Start the SDR driver first."
                        e is java.net.SocketTimeoutException -> "The SDR stopped sending data."
                        else -> e.message ?: "Connection lost."
                    }
                )
            }
        } finally {
            runCatching { socket?.close() }
        }
    }

    companion object {
        const val ADSB_HZ = 1_090_000_000L
        const val ADSB_RATE = 2_000_000
        const val SPECTRUM_RATE = 1_024_000
        const val FFT_SIZE = 1024
        const val CHUNK = 1 shl 17 // 128 KiB ≈ 32 ms at 2 MS/s
        const val UI_INTERVAL_MS = 100L
        const val CONNECT_TIMEOUT_MS = 4_000
        const val READ_TIMEOUT_MS = 5_000
    }
}
