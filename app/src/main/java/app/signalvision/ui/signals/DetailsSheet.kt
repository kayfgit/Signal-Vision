package app.signalvision.ui.signals

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.signalvision.signals.DeviceType
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalSource
import app.signalvision.signals.label
import app.signalvision.signals.makerName
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric

/** Everything the app knows about one signal, as label and value rows. */
@Composable
fun DetailsSheet(source: SignalSource, onDismiss: () -> Unit) {
    Sheet(onDismiss, title = source.label) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            items(detailRows(source), key = { it.first }) { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = Blackout.TextDim)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        value,
                        style = MaterialTheme.typography.bodyMedium.merge(Numeric),
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** The rows for [DetailsSheet]: only what's known, in a fixed order. */
internal fun detailRows(s: SignalSource): List<Pair<String, String>> {
    val rows = ArrayList<Pair<String, String>>()
    fun add(label: String, value: Any?) {
        val v = value?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (rows.none { it.first == label }) rows += label to v
    }
    val n = s.network
    val id = s.identity
    add("Type", if (s.kind == SignalKind.WIFI) "Wi-Fi network" else "Bluetooth device")
    if (s.customName != null) add("Your name", s.customName)
    if (s.name != null) add(if (s.kind == SignalKind.WIFI) "Network name" else "Broadcast name", s.name)
    n?.hiddenNameLength?.let { add("Hidden name", "$it characters long") }
    if (s.kind == SignalKind.WIFI && s.name == null && n?.hiddenNameLength == null) add("Hidden name", "Not broadcast")
    if (id != null && id.specificity > Identity.MAKER) add("Says it is", id.label)
    id?.type?.let { add("Kind", typeName(it)) }
    add("Made by", s.makerName)
    n?.wpsDevice?.let { w ->
        add("Device", w.model)
        add("Device name", w.deviceName?.takeUnless { w.model?.contains(it) == true })
        add("Device type", w.categoryName)
    }
    s.sameRouterAs?.let { add("Same router as", it) }
    if (s.assessment.reasons.isNotEmpty()) add("Camera-like", s.assessment.reasons.joinToString("; "))
    add("Signal", "${s.smoothedRssi.toInt()} dBm")
    if (s.kind == SignalKind.WIFI) {
        add("Security", n?.security)
        if (n != null) add("WPS push-button", if (n.wps) "On" else "Off")
        add(
            "Channel",
            listOfNotNull(
                band(s.frequencyMhz),
                n?.channel?.let { "channel $it" },
                n?.widthMhz?.let { "$it MHz wide" }
            ).joinToString(" · ")
        )
        add("Standard", n?.generation)
        n?.streams?.let { add("Antenna streams", it) }
        n?.stations?.let { add("Devices connected", it) }
        n?.channelBusyPercent?.let { add("Channel busy", "$it%") }
        add("Country", n?.country)
        if (n?.vendorTags?.isNotEmpty() == true) add("Chips / software", n.vendorTags.joinToString(", "))
        if (n?.rttResponder == true) add("Distance pings", "Supported (precise Locate)")
        if (n?.passpoint == true) add("Passpoint", "Yes (carrier or provider hotspot)")
        if (s.connected) add("Connected", "This phone")
    } else {
        s.txPower?.let { add("Transmit power", "$it dBm") }
    }
    add("Address", s.address)
    if (s.privateAddress) add("Address kind", "Private (made up, can change)")
    if (s.addressChanges > 0) add("Address changes followed", s.addressChanges)
    return rows
}

private fun typeName(t: DeviceType) = when (t) {
    DeviceType.PHONE -> "Phone"
    DeviceType.COMPUTER -> "Computer"
    DeviceType.WATCH -> "Watch"
    DeviceType.EARBUDS -> "Earbuds"
    DeviceType.HEADPHONES -> "Headphones"
    DeviceType.SPEAKER -> "Speaker"
    DeviceType.TV -> "TV or streaming device"
    DeviceType.TRACKER -> "Tracker"
    DeviceType.BEACON -> "Beacon"
    DeviceType.INPUT -> "Keyboard, mouse or controller"
    DeviceType.HEALTH -> "Health or fitness sensor"
    DeviceType.OTHER -> "Other"
}

internal fun band(mhz: Int?) = when (mhz) {
    null -> null
    in 2400..2500 -> "2.4 GHz"
    in 4900..5900 -> "5 GHz"
    in 5925..7125 -> "6 GHz"
    else -> "$mhz MHz"
}
