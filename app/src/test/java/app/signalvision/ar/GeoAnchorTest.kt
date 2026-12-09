package app.signalvision.ar

import app.signalvision.log.LocalFrame
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoAnchorTest {

    private val lat0 = -23.55
    private val lon0 = -46.63
    private val frame = LocalFrame(lat0, lon0)
    private val north = Vec3(0f, 0f, -1f)

    private fun latOf(northM: Float) = frame.lat(northM)
    private fun lonOf(eastM: Float) = frame.lon(eastM)

    @Test
    fun `nothing until there is a fix and a heading`() {
        val a = GeoAnchor()
        assertNull(a.toWorld(lat0, lon0, 0f))
        a.addFix(lat0, lon0, 5f, Vec3.ZERO, 0L)
        assertNull(a.toWorld(lat0, lon0, 0f))
        repeat(GeoAnchor.MIN_HEADINGS) { a.addHeading(0f, north) }
        assertNotNull(a.toWorld(lat0, lon0, 0f))
    }

    @Test
    fun `world forward facing east puts an eastern point straight ahead`() {
        val a = GeoAnchor()
        // The phone looks along world -Z and the compass says that's east.
        repeat(20) { a.addHeading(90f, north) }
        assertEquals(-90f, a.yawOffsetDeg!!, 0.01f)
        a.addFix(lat0, lon0, 5f, Vec3(1f, 0f, 2f), 0L)
        val p = a.toWorld(lat0, lonOf(10f), 0f)!!
        assertEquals(1f, p.x, 0.05f)
        assertEquals(2f - 10f, p.z, 0.05f)
        // And north is to the left (-X).
        val q = a.toWorld(latOf(10f), lon0, 0f)!!
        assertEquals(1f - 10f, q.x, 0.05f)
        assertEquals(2f, q.z, 0.05f)
    }

    @Test
    fun `headings either side of north average to north, not south`() {
        val a = GeoAnchor()
        repeat(30) { i -> a.addHeading(if (i % 2 == 0) 350f else 10f, north) }
        val off = a.yawOffsetDeg!!
        assertTrue("offset $off", off < 1f || off > 359f || (off > -1f && off < 1f))
        assertTrue(a.headingSpreadDeg!! < 15f)
    }

    @Test
    fun `looking at the floor gives no heading`() {
        val a = GeoAnchor()
        repeat(20) { a.addHeading(123f, Vec3(0.05f, -0.99f, 0f)) }
        assertNull(a.yawOffsetDeg)
    }

    @Test
    fun `GPS jitter while standing still averages out`() {
        val rnd = Random(4)
        val a = GeoAnchor()
        repeat(20) { a.addHeading(0f, north) }
        repeat(30) { i ->
            a.addFix(latOf(rnd.nextFloat() * 16f - 8f), lonOf(rnd.nextFloat() * 16f - 8f), 8f, Vec3.ZERO, i * 1000L)
        }
        val p = a.toWorld(latOf(20f), lon0, 0f)!!
        assertTrue("error ${hypot(p.x, p.z + 20f)}", hypot(p.x, p.z + 20f) < 3f)
    }

    @Test
    fun `walking keeps targets fixed in the world`() {
        val a = GeoAnchor()
        repeat(20) { a.addHeading(0f, north) }
        // Walk 30 m north (world -Z), GPS agreeing.
        for (i in 0..30) a.addFix(latOf(i.toFloat()), lon0, 5f, Vec3(0f, 0f, -i.toFloat()), i * 1000L)
        val p = a.toWorld(latOf(50f), lonOf(5f), 0f)!!
        assertEquals(5f, p.x, 0.2f)
        assertEquals(-50f, p.z, 0.2f)
    }

    @Test
    fun `old and inaccurate fixes are ignored`() {
        val a = GeoAnchor()
        repeat(20) { a.addHeading(0f, north) }
        a.addFix(latOf(500f), lon0, 5f, Vec3.ZERO, 0L) // stale and wrong
        a.addFix(lat0, lon0, 200f, Vec3.ZERO, 200_000L) // too inaccurate
        a.addFix(lat0, lon0, 5f, Vec3.ZERO, 200_000L)
        val p = a.toWorld(latOf(10f), lon0, 0f)!!
        assertEquals(-10f, p.z, 0.1f)
    }

    @Test
    fun `clear forgets everything`() {
        val a = GeoAnchor()
        repeat(20) { a.addHeading(0f, north) }
        a.addFix(lat0, lon0, 5f, Vec3.ZERO, 0L)
        a.clear()
        assertNull(a.toWorld(lat0, lon0, 0f))
        assertNull(a.yawOffsetDeg)
    }
}
