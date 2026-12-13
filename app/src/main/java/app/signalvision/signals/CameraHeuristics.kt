package app.signalvision.signals

enum class Suspicion { NONE, POSSIBLE, LIKELY }

/** Whether a Wi-Fi network or Bluetooth device looks like a camera, and why (in plain words). */
data class Assessment(val level: Suspicion, val reasons: List<String>) {
    companion object {
        val NONE = Assessment(Suspicion.NONE, emptyList())
    }
}

/**
 * Rules of thumb for spotting cameras from what they broadcast: who made the radio (MAC prefix or
 * Bluetooth company ID) and the network or device name. Cameras often broadcast their own Wi-Fi network
 * during setup, and cheap ones all the time, usually with a recognisable default name.
 */
object CameraHeuristics {

    private class NameRule(pattern: String, val label: String) {
        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    /** Names that point at a specific camera brand, app or default camera network. */
    private val strongNames = listOf(
        NameRule("^hik([-_ ]|vision|\\d)", "Hikvision"),
        NameRule("ezviz", "EZVIZ"),
        NameRule("^(dahua|dh[-_]ipc)", "Dahua"),
        NameRule("^imou", "Imou"),
        NameRule("reolink", "Reolink"),
        NameRule("^tapo[_ -]?(c\\d|cam)", "Tapo camera"),
        NameRule("^wyze", "Wyze"),
        NameRule("^arlo", "Arlo"),
        NameRule("^ring[ _-]?(setup|cam|doorbell|stick)", "Ring"),
        NameRule("^blink[ _-]", "Blink"),
        NameRule("eufy ?cam|^eufy[ _-]?(security|doorbell)", "eufy"),
        NameRule("^yi[-_ ]?(home|cam|dome|outdoor)", "YI"),
        NameRule("^(lorex|swann|amcrest|foscam|annke|zmodo|uniview|vivotek|intelbras[ _-]?(im|ic|vip))", "camera brand"),
        NameRule("^(ip[-_ ]?cam(era)?|ipc)([-_ 0-9]|$)", "IP camera"),
        NameRule("^(v380|mv\\d{6,})", "V380 camera"),
        NameRule("^gw_ap", "Yoosee camera"),
        NameRule("^(icsee|xmeye)", "ICSee / XMEye camera"),
        NameRule("^(cloudcam|hdcam|hd[-_ ]?minicam|bvcam)|minicam", "IP camera"),
        NameRule("^(dvr|nvr)([-_ 0-9]|$)|cctv", "camera recorder"),
        NameRule("^(cam|camera)[-_ ]?[0-9a-f]{3,}$", "default camera name")
    )

    /** Names that only mention cameras or similar devices (also in Portuguese and Spanish). */
    private val weakNames = listOf(
        NameRule("\\b(cams?|camera|câmera|camara|câmara|webcam|babycam)\\b", "mentions a camera"),
        NameRule("doorbell|campainha|baby ?monitor|vigil[aâ]ncia|seguran[cç]a|security", "security device name"),
        NameRule("^smartlife-[0-9a-f]{4}", "smart-device setup network")
    )

    /** [saysCamera]: its Wi-Fi setup info (WPS) gives "camera" as its device type. */
    fun assess(name: String?, vendor: Vendor?, saysCamera: Boolean = false): Assessment {
        val n = name?.trim().orEmpty()
        val strong = if (n.isEmpty()) null else strongNames.firstOrNull { it.regex.containsMatchIn(n) }
        val weak = if (n.isEmpty() || strong != null) null else weakNames.firstOrNull { it.regex.containsMatchIn(n) }
        val reasons = ArrayList<String>()
        if (saysCamera) reasons += "Says it's a camera in its Wi-Fi setup info"
        if (vendor?.category == VendorCategory.CAMERA) reasons += "Made by ${vendor.name}, a camera maker"
        if (strong != null) reasons += "Name looks like ${article(strong.label)} ${strong.label}"
        if (weak != null) reasons += "Name: ${weak.label}"
        val level = when {
            saysCamera || vendor?.category == VendorCategory.CAMERA || strong != null -> Suspicion.LIKELY
            weak != null && vendor?.category == VendorCategory.MIXED -> Suspicion.LIKELY
            weak != null -> Suspicion.POSSIBLE
            else -> Suspicion.NONE
        }
        if (level != Suspicion.NONE && vendor?.category == VendorCategory.MIXED) {
            reasons += "Made by ${vendor.name}, which also makes cameras"
        }
        return if (level == Suspicion.NONE) Assessment.NONE else Assessment(level, reasons)
    }

    /** "an" before a vowel ("an IP camera", "an EZVIZ"), else "a". */
    private fun article(word: String) = if (word.firstOrNull()?.lowercaseChar()?.let { it in "aeiou" } == true) "an" else "a"
}
