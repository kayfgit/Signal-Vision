package app.signalvision.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserCamerasTest {
    private val today = "2026-12-09"

    @Test fun everyKindRoundTripsThroughOsmTags() {
        for (kind in CameraKind.entries) {
            val tags = UserCameras.toTags(CameraDraft(kind, directionDeg = 90), today)
            val cam = Camera(UserCameras.id(1), 0.0, 0.0, tags)
            assertEquals(kind, cam.kind)
            assertEquals(kind, UserCameras.toDraft(tags).kind)
        }
    }

    @Test fun directionAndDetailsBecomeTagsTheMapUnderstands() {
        val tags = UserCameras.toTags(
            CameraDraft(CameraKind.FIXED, directionDeg = -45, area = "public", operator = " Shop ", note = ""),
            today
        )
        assertEquals("315", tags["camera:direction"])
        assertEquals("public", tags["surveillance"])
        assertEquals("Shop", tags["operator"])
        assertFalse("note" in tags)
        assertEquals(today, tags["check_date"])
        val cam = Camera(UserCameras.id(7), 1.0, 2.0, tags)
        assertEquals(315.0, cam.directions.single().center, 0.0)
        assertTrue(cam.isUserAdded)
        assertEquals("2026-12-09", cam.lastChecked)
        assertEquals(CameraDraft(CameraKind.FIXED, 315, "public", "Shop", null), UserCameras.toDraft(tags))
    }

    @Test fun guardPostsHaveNoDirection() {
        assertFalse("camera:direction" in UserCameras.toTags(CameraDraft(CameraKind.GUARD, directionDeg = 10), today))
    }

    @Test fun ids() {
        assertEquals(12L, UserCameras.rowId("user/12"))
        assertNull(UserCameras.rowId("node/12"))
        assertFalse(Camera("node/1", 0.0, 0.0, emptyMap()).isUserAdded)
    }

    @Test fun geoJsonExportHasPointsAndTags() {
        val cams = listOf(Camera(UserCameras.id(1), -23.5, -46.6, UserCameras.toTags(CameraDraft(CameraKind.DOME), today)))
        val root = Json.parseToJsonElement(UserCameras.geoJson(cams)).jsonObject
        val f = root["features"]!!.jsonArray.single().jsonObject
        val coords = f["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        assertEquals(-46.6, coords[0].jsonPrimitive.double, 0.0) // GeoJSON is lon, lat
        assertEquals("dome", f["properties"]!!.jsonObject["camera:type"]!!.jsonPrimitive.content)
    }

    @Test fun osmEditorLink() {
        assertEquals("https://www.openstreetmap.org/edit?editor=id#map=20/-23.500000/-46.600000", UserCameras.osmEditUrl(-23.5, -46.6))
    }
}
