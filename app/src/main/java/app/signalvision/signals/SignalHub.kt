package app.signalvision.signals

import android.annotation.SuppressLint
import android.content.Context
import app.signalvision.data.BleScanner
import app.signalvision.data.WifiScanner
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

/**
 * One set of Wi-Fi and Bluetooth scanners for the whole app, shared by the Signals and AR screens and
 * the background recorder. Scanning runs while anyone holds it ([acquire] / [release]). Main thread.
 */
class SignalHub private constructor(context: Context) {

    private val app = context.applicationContext
    private val vendors = runCatching {
        app.assets.open("vendors.tsv").bufferedReader().use { VendorDb.parse(it.readText()) }
    }.getOrDefault(VendorDb.EMPTY)

    private val makers = runCatching {
        app.assets.open("bt_makers.tsv").bufferedReader().use { Makers.parse(it.readText()) }
    }.getOrDefault(Makers.EMPTY)

    /** 54k MAC prefixes: read in the background so the first screen isn't held up. */
    @Volatile private var macMakers = MacMakers.EMPTY

    val store = SignalStore(vendors, makers) { macMakers }

    init {
        thread(isDaemon = true, name = "mac-makers") {
            macMakers = runCatching {
                app.assets.open("mac_makers.tsv").bufferedReader().use { MacMakers.parse(it.readText()) }
            }.getOrDefault(MacMakers.EMPTY)
        }
    }

    private val listeners = CopyOnWriteArrayList<(Observation) -> Unit>()
    private val wifi = WifiScanner(
        app,
        onResults = { obs -> store.addAll(obs).forEach(::emit) },
        onConnected = { store.setConnected(it) }
    )
    private val ble = BleScanner(app) { if (store.add(it)) emit(it) }
    val wifiState: StateFlow<WifiScanner.State> = wifi.state
    val bleState: StateFlow<BleScanner.State> = ble.state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Who is using the scanners, and how often each wants Wi-Fi scans. */
    private val users = ConcurrentHashMap<String, () -> Long>()

    fun acquire(user: String, wifiIntervalMs: () -> Long = { DEFAULT_WIFI_INTERVAL_MS }) {
        val first = users.isEmpty()
        users[user] = wifiIntervalMs
        if (first) start()
    }

    fun release(user: String) {
        if (users.remove(user) != null && users.isEmpty()) stop()
    }

    /** After the user fixed something (permission, Bluetooth, location). */
    fun restart() {
        if (users.isEmpty()) return
        stop()
        start()
    }

    fun scanNow() = wifi.scanNow()

    /** Called for every new sighting that counted (on the thread the scanner reported on). */
    fun addListener(l: (Observation) -> Unit) = listeners.add(l)

    fun removeListener(l: (Observation) -> Unit) = listeners.remove(l)

    private fun emit(o: Observation) = listeners.forEach { it(o) }

    private fun start() {
        // The most eager user decides; Android limits scans anyway.
        wifi.start(scope) { users.values.minOfOrNull { it() } ?: DEFAULT_WIFI_INTERVAL_MS }
        ble.start()
    }

    private fun stop() {
        wifi.stop()
        ble.stop()
    }

    companion object {
        const val DEFAULT_WIFI_INTERVAL_MS = 30_000L

        // Holds only the application context, which lives as long as the app: no leak.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: SignalHub? = null

        fun get(context: Context): SignalHub = instance ?: synchronized(this) {
            instance ?: SignalHub(context).also { instance = it }
        }
    }
}
