package app.signalvision.data

/**
 * Interprets OSM surveillance tags.
 * Reference: https://wiki.openstreetmap.org/wiki/Tag:man_made%3Dsurveillance
 */
object TagParser {

    private val cardinals = listOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
    ).mapIndexed { i, c -> c to i * 22.5 }.toMap()

    fun kind(tags: Map<String, String>): CameraKind {
        if (tags["highway"] == "speed_camera" || tags["enforcement"] != null) return CameraKind.SPEED
        when (tags["surveillance:type"]?.lowercase()) {
            "alpr", "anpr" -> return CameraKind.ALPR
            "guard" -> return CameraKind.GUARD
        }
        return when (tags["camera:type"]?.lowercase()) {
            "dome" -> CameraKind.DOME
            "panning", "ptz" -> CameraKind.PTZ
            "fixed" -> CameraKind.FIXED
            else -> CameraKind.UNKNOWN
        }
    }

    /** Typical horizontal field of view used to draw a wedge when OSM gives only a direction. */
    fun defaultFov(kind: CameraKind): Double = when (kind) {
        CameraKind.FIXED -> 60.0
        CameraKind.DOME -> 90.0
        CameraKind.PTZ -> 90.0
        CameraKind.ALPR -> 40.0
        CameraKind.SPEED -> 30.0
        CameraKind.UNKNOWN -> 60.0
        CameraKind.GUARD -> 0.0
    }

    fun directions(tags: Map<String, String>, kind: CameraKind): List<Sector> {
        if (kind == CameraKind.GUARD) return emptyList()
        val raw = tags["camera:direction"] ?: tags["direction"]
        val fov = defaultFov(kind)
        val parsed = raw?.split(';')?.mapNotNull { parseOne(it.trim(), fov) }.orEmpty()
        if (parsed.isNotEmpty()) return parsed
        return if (kind == CameraKind.PTZ) listOf(Sector(0.0, 360.0)) else emptyList()
    }

    /** Parses "90", "NE", or a clockwise range "45-135" / "NE-SE". */
    internal fun parseOne(value: String, fov: Double): Sector? {
        if (value.isEmpty()) return null
        val dash = value.indexOf('-', startIndex = 1) // startIndex 1 so "-30" stays a number
        if (dash > 0) {
            val from = angle(value.substring(0, dash).trim()) ?: return null
            val to = angle(value.substring(dash + 1).trim()) ?: return null
            var width = normalize(to - from)
            if (width == 0.0) width = 360.0
            return Sector(normalize(from + width / 2), width)
        }
        return angle(value)?.let { Sector(it, fov) }
    }

    internal fun angle(value: String): Double? {
        cardinals[value.uppercase()]?.let { return it }
        return value.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::normalize)
    }

    internal fun normalize(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

    /** Human-readable compass name for a bearing, e.g. 47 -> "NE". */
    fun compassName(deg: Double): String {
        val names = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return names[(((normalize(deg) + 22.5) / 45.0).toInt()) % 8]
    }
}
