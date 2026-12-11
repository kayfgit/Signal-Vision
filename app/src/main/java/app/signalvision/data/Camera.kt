package app.signalvision.data

/**
 * What kind of surveillance point an OSM element describes.
 * The key is the stable string used in map feature properties and filters.
 */
enum class CameraKind(val key: String, val label: String, val color: Long) {
    FIXED("fixed", "Fixed camera", 0xFF5E9EFF),
    DOME("dome", "Dome camera", 0xFFBF5AF2),
    PTZ("ptz", "Panning camera", 0xFFFF453A),
    ALPR("alpr", "Plate reader", 0xFFFFD60A),
    SPEED("speed", "Speed camera", 0xFFFF9F0A),
    GUARD("guard", "Guard post", 0xFF30D158),
    UNKNOWN("camera", "Camera", 0xFF98989D);

    companion object {
        fun fromKey(key: String?): CameraKind? = entries.firstOrNull { it.key == key }
    }
}

/** One surveillance point from OpenStreetMap. */
data class Camera(
    /** "node/123" or "way/456". */
    val id: String,
    val lat: Double,
    val lon: Double,
    val tags: Map<String, String>,
    /** From the zoomed-out overview: only the tags needed to draw it (the rest load when you zoom in). */
    val light: Boolean = false
) {
    val kind: CameraKind = TagParser.kind(tags)

    /** Viewing directions in degrees (0 = north, clockwise). Empty if unknown. */
    val directions: List<Sector> = TagParser.directions(tags, kind)

    /** Added by you on this phone (not from OpenStreetMap). */
    val isUserAdded: Boolean get() = id.startsWith(UserCameras.ID_PREFIX)

    val osmType: String get() = id.substringBefore('/')
    val osmId: String get() = id.substringAfter('/')
    val osmUrl: String get() = "https://www.openstreetmap.org/$id"

    val operator: String? get() = tags["operator"]
    val name: String? get() = tags["name"]

    /** public / outdoor / indoor. */
    val area: String? get() = tags["surveillance"]
    val zone: String? get() = tags["surveillance:zone"]
    val mount: String? get() = tags["camera:mount"]
    val manufacturer: String? get() = tags["manufacturer"] ?: tags["camera:manufacturer"]
    val lastChecked: String? get() = tags["check_date"] ?: tags["survey:date"]
}

/**
 * A field-of-view wedge. [center] and [width] are in degrees.
 * width = 360 means "covers all around" (e.g. a panning camera with no stated direction).
 */
data class Sector(val center: Double, val width: Double)

/** Axis-aligned lat/lon box. */
data class BBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east
    val heightDeg get() = north - south
    val widthDeg get() = east - west
}
