package app.signalvision.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What you fill in when adding a camera yourself. */
data class CameraDraft(
    val kind: CameraKind = CameraKind.UNKNOWN,
    /** Which way it faces, degrees clockwise from north, or null if unknown. */
    val directionDeg: Int? = null,
    /** "public", "outdoor", "indoor", or null. */
    val area: String? = null,
    val operator: String? = null,
    val note: String? = null
)

/**
 * Cameras you add are stored as OpenStreetMap tags, so they're drawn and described exactly like mapped
 * ones, and could be copied to OpenStreetMap as they are.
 */
object UserCameras {
    const val ID_PREFIX = "user/"

    fun id(rowId: Long) = "$ID_PREFIX$rowId"

    fun rowId(cameraId: String): Long? = cameraId.takeIf { it.startsWith(ID_PREFIX) }?.removePrefix(ID_PREFIX)?.toLongOrNull()

    /** OSM tags for a draft. [today] goes in check_date ("2026-12-09"). */
    fun toTags(d: CameraDraft, today: String): Map<String, String> = buildMap {
        when (d.kind) {
            CameraKind.SPEED -> put("highway", "speed_camera")

            else -> {
                put("man_made", "surveillance")
                when (d.kind) {
                    CameraKind.ALPR -> put("surveillance:type", "ALPR")
                    CameraKind.GUARD -> put("surveillance:type", "guard")
                    else -> put("surveillance:type", "camera")
                }
                when (d.kind) {
                    CameraKind.FIXED -> put("camera:type", "fixed")
                    CameraKind.DOME -> put("camera:type", "dome")
                    CameraKind.PTZ -> put("camera:type", "panning")
                    else -> Unit
                }
            }
        }
        if (d.kind != CameraKind.GUARD) d.directionDeg?.let { put("camera:direction", (((it % 360) + 360) % 360).toString()) }
        d.area?.let { put("surveillance", it) }
        d.operator?.trim()?.takeIf { it.isNotEmpty() }?.let { put("operator", it) }
        d.note?.trim()?.takeIf { it.isNotEmpty() }?.let { put("note", it) }
        put("check_date", today)
    }

    /** Reads a draft back from tags, for editing. */
    fun toDraft(tags: Map<String, String>): CameraDraft {
        val kind = TagParser.kind(tags)
        return CameraDraft(
            kind = kind,
            directionDeg = tags["camera:direction"]?.toDoubleOrNull()?.toInt(),
            area = tags["surveillance"],
            operator = tags["operator"],
            note = tags["note"]
        )
    }

    /** A GeoJSON file of [cameras] with their OSM tags, for sharing or importing into an OSM editor. */
    fun geoJson(cameras: List<Camera>): String = JsonObject(
        mapOf(
            "type" to JsonPrimitive("FeatureCollection"),
            "features" to JsonArray(
                cameras.map { c ->
                    buildJsonObject {
                        put("type", "Feature")
                        put(
                            "geometry",
                            buildJsonObject {
                                put("type", "Point")
                                put("coordinates", JsonArray(listOf(JsonPrimitive(c.lon), JsonPrimitive(c.lat))))
                            }
                        )
                        put("properties", JsonObject(c.tags.mapValues { JsonPrimitive(it.value) }))
                    }
                }
            )
        )
    ).toString()

    /** Opens the OpenStreetMap web editor zoomed in on a spot, to add a camera there with your own account. */
    fun osmEditUrl(lat: Double, lon: Double) =
        "https://www.openstreetmap.org/edit?editor=id#map=20/%.6f/%.6f".format(java.util.Locale.ROOT, lat, lon)
}
