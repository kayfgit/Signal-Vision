package app.signalvision.data

/**
 * What kind of surveillance point an OSM element describes.
 * The key is the stable string used in map feature properties and filters.
 */
enum class CameraKind(val key: String, val label: String, val color: Long) {
    FIXED("fixed", "Fixed camera", 0xFF00F0FF),
    DOME("dome", "Dome camera", 0xFFB967FF),
    PTZ("ptz", "PTZ / panning camera", 0xFFFF2A6D),
    ALPR("alpr", "License-plate reader (ALPR)", 0xFFFCEE0A),
    SPEED("speed", "Speed / traffic enforcement", 0xFFFF8A00),
    GUARD("guard", "Guard / staffed post", 0xFF05FFA1),
    UNKNOWN("camera", "Camera (type unknown)", 0xFF9EEBFF);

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
    val tags: Map<String, String>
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
