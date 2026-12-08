package app.signalvision.detect

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotDetectorTest {
    private val detector = SpotDetector()

    @Test fun findsASmallBrightSpotInTheDark() {
        val spots = detector.detect(FrameBuilder().spot(80, 60, radius = 1).build())
        assertEquals(1, spots.size)
        val s = spots.single()
        assertEquals(80.5f / 320, s.x, 0.01f)
        assertEquals(60.5f / 240, s.y, 0.01f)
        assertEquals(SpotColor.WHITE, s.color)
        assertTrue(s.contrast > 200)
    }

    @Test fun findsASinglePixelLed() {
        assertEquals(1, detector.detect(FrameBuilder().spot(200, 100, radius = 0).build()).size)
    }

    @Test fun findsSeveralSpots() {
        val f = FrameBuilder().spot(40, 40).spot(160, 120).spot(280, 200).build()
        assertEquals(3, detector.detect(f).size)
    }

    @Test fun nothingInPlainNoise() {
        assertTrue(detector.detect(FrameBuilder(noise = 12).build()).isEmpty())
    }

    @Test fun ignoresBigBrightAreasLikeLampsAndWindows() {
        assertTrue(detector.detect(FrameBuilder().rect(100, 80, 140, 120).build()).isEmpty())
    }

    @Test fun ignoresLinesAndEdges() {
        assertTrue(detector.detect(FrameBuilder().rect(50, 100, 62, 100).build()).isEmpty())
    }

    @Test fun ignoresSpotsInsideABrightArea() {
        // A dot on a lit wall is not isolated.
        val f = FrameBuilder(background = 200, noise = 4).spot(100, 100, value = 255).build()
        assertTrue(detector.detect(f).isEmpty())
    }

    @Test fun ignoresDimSpots() {
        assertTrue(detector.detect(FrameBuilder().spot(80, 60, value = 70).build()).isEmpty())
    }

    @Test fun classifiesColours() {
        val f = FrameBuilder()
            .spot(50, 50, du = 25, dv = 25) // purple-pink: how phones see 850 nm IR
            .spot(150, 50) // white
            .spot(250, 50, du = -10, dv = 60) // red standby LED
            .build()
        val byX = detector.detect(f).sortedBy { it.x }.map { it.color }
        assertEquals(listOf(SpotColor.PURPLE, SpotColor.WHITE, SpotColor.COLORED), byX)
    }

    @Test fun higherSensitivityFindsFainterSpots() {
        val f = FrameBuilder().spot(80, 60, value = 120).build()
        assertTrue(SpotDetector(Sensitivity.LOW).detect(f).isEmpty())
        assertEquals(1, SpotDetector(Sensitivity.HIGH).detect(f).size)
    }

    @Test fun downsamplingKeepsTinySpotsAndReadsStridedPlanes() {
        // 640x480 YUV_420_888 with row padding and interleaved chroma (pixelStride 2), like many phones.
        val w = 640
        val h = 480
        val yRow = 704
        val uvRow = 704
        val yBuf = ByteArray(yRow * h) { 20 }
        yBuf[301 * yRow + 401] = 255.toByte() // one bright camera pixel at (401, 301)
        val uv = ByteArray(uvRow * h / 2) { 128.toByte() }
        val frame = Frame.fromYuv420(w, h, ByteBuffer.wrap(yBuf), yRow, 1, ByteBuffer.wrap(uv), ByteBuffer.wrap(uv), uvRow, 2)
        assertEquals(320, frame.width)
        assertEquals(240, frame.height)
        assertEquals(255, frame.luma(200, 150))
        val s = detector.detect(frame).single()
        assertEquals(401f / 640, s.x, 0.01f)
        assertEquals(301f / 480, s.y, 0.01f)
    }
}
