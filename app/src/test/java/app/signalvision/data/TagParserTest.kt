package app.signalvision.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagParserTest {

    private fun cam(vararg tags: Pair<String, String>) = Camera("node/1", 0.0, 0.0, tags.toMap())

    @Test fun kindFromTags() {
        assertEquals(CameraKind.DOME, cam("man_made" to "surveillance", "camera:type" to "dome").kind)
        assertEquals(CameraKind.PTZ, cam("camera:type" to "panning").kind)
        assertEquals(CameraKind.FIXED, cam("camera:type" to "fixed").kind)
        assertEquals(CameraKind.ALPR, cam("surveillance:type" to "ALPR", "camera:type" to "fixed").kind)
        assertEquals(CameraKind.GUARD, cam("surveillance:type" to "guard").kind)
        assertEquals(CameraKind.SPEED, cam("highway" to "speed_camera").kind)
        assertEquals(CameraKind.UNKNOWN, cam("man_made" to "surveillance").kind)
    }

    @Test fun numericAndCardinalDirections() {
        assertEquals(listOf(Sector(90.0, 60.0)), cam("camera:type" to "fixed", "camera:direction" to "90").directions)
        assertEquals(listOf(Sector(45.0, 60.0)), cam("camera:direction" to "NE").directions)
        assertEquals(listOf(Sector(337.5, 60.0)), cam("direction" to "nnw").directions)
        assertEquals(listOf(Sector(330.0, 60.0)), cam("camera:direction" to "-30").directions)
        assertEquals(listOf(Sector(10.0, 60.0)), cam("camera:direction" to "370").directions)
    }

    @Test fun multipleAndRanges() {
        val multi = cam("camera:direction" to "0;180").directions
        assertEquals(listOf(Sector(0.0, 60.0), Sector(180.0, 60.0)), multi)
        assertEquals(listOf(Sector(90.0, 90.0)), cam("camera:direction" to "45-135").directions)
        // Range across north: 315 -> 45 clockwise is 90 wide, centred on 0.
        assertEquals(listOf(Sector(0.0, 90.0)), cam("camera:direction" to "NW-NE").directions)
    }

    @Test fun cameraDirectionWinsOverDirection() {
        assertEquals(90.0, cam("camera:direction" to "90", "direction" to "180").directions.single().center, 0.0)
    }

    @Test fun invalidDirectionsIgnored() {
        assertTrue(cam("camera:direction" to "sideways").directions.isEmpty())
        assertTrue(cam("camera:direction" to "").directions.isEmpty())
        assertNull(TagParser.parseOne("NaN", 60.0))
    }

    @Test fun panningWithoutDirectionCoversAllAround() {
        assertEquals(listOf(Sector(0.0, 360.0)), cam("camera:type" to "panning").directions)
    }

    @Test fun guardsHaveNoCone() {
        assertTrue(cam("surveillance:type" to "guard", "direction" to "90").directions.isEmpty())
    }

    @Test fun compassNames() {
        assertEquals("N", TagParser.compassName(0.0))
        assertEquals("N", TagParser.compassName(359.0))
        assertEquals("NE", TagParser.compassName(47.0))
        assertEquals("S", TagParser.compassName(181.0))
        assertEquals("W", TagParser.compassName(-90.0))
    }
}
