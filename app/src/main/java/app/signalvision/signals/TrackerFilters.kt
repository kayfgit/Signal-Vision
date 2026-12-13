package app.signalvision.signals

/**
 * What a background scan asks Android to report: only item trackers. Android stops unfiltered Bluetooth scans
 * when the screen is off, and filters let the Bluetooth chip do the matching, which saves battery. Each entry
 * matches the same advertisements [DeviceIdentifier] calls a tracker (kept in step by a test).
 */
object TrackerFilters {

    sealed interface Spec {
        val label: String

        /** Manufacturer data from [companyId] that starts with [prefix] (bits in [mask]). */
        data class Maker(val companyId: Int, val prefix: Int, val mask: Int, override val label: String) : Spec

        /** The 16-bit service [uuid], listed or with service data. */
        data class Service(val uuid: Int, override val label: String) : Spec

        /** Service data for [uuid] whose first byte matches [prefix] under [mask]. */
        data class ServiceData(val uuid: Int, val prefix: Int, val mask: Int, override val label: String) : Spec
    }

    val specs: List<Spec> = listOf(
        // Find My "away from owner" message: AirTags and other Find My tags.
        Spec.Maker(DeviceIdentifier.APPLE, prefix = 0x12, mask = 0xFF, label = "AirTag and Find My tags"),
        Spec.Service(0xFD5A, "Samsung SmartTag"),
        Spec.Service(0xFEED, "Tile"),
        Spec.Service(0xFE33, "Chipolo"),
        Spec.Service(0xFA25, "Pebblebee"),
        // Eddystone frames 0x40 / 0x41: Google's Find Hub network.
        Spec.ServiceData(0xFEAA, prefix = 0x40, mask = 0xFE, label = "Find Hub tags")
    )

    /** Whether [a] passes any filter (what Android would report). */
    fun matches(a: Advert): Boolean = specs.any { spec ->
        when (spec) {
            is Spec.Maker -> a.manufacturerData[spec.companyId]?.firstOrNull()?.let { (it.toInt() and spec.mask) == spec.prefix } == true
            is Spec.Service -> spec.uuid in a.serviceUuids || spec.uuid in a.serviceData
            is Spec.ServiceData -> a.serviceData[spec.uuid]?.firstOrNull()?.let { (it.toInt() and spec.mask) == spec.prefix } == true
        }
    }

    /** The full 128-bit form of a 16-bit Bluetooth UUID. */
    fun uuidString(uuid16: Int): String = "0000%04x-0000-1000-8000-00805f9b34fb".format(uuid16)
}
