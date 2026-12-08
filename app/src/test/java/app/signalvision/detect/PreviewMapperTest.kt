package app.signalvision.detect

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewMapperTest {
    private fun assertPoint(ex: Float, ey: Float, p: Pair<Float, Float>) {
        assertEquals("x", ex, p.first, 0.01f)
        assertEquals("y", ey, p.second, 0.01f)
    }

    @Test fun rotatesClockwise() {
        // The buffer's top-left corner, after rotating the image clockwise...
        assertPoint(0f, 0f, PreviewMapper.toUpright(0f, 0f, 0))
        assertPoint(1f, 0f, PreviewMapper.toUpright(0f, 0f, 90)) // ...ends up top-right
        assertPoint(1f, 1f, PreviewMapper.toUpright(0f, 0f, 180))
        assertPoint(0f, 1f, PreviewMapper.toUpright(0f, 0f, 270))
        assertPoint(0.75f, 0.1f, PreviewMapper.toUpright(0.1f, 0.25f, 90))
    }

    @Test fun portraitPhoneBackCamera() {
        // 640x480 landscape buffer rotated 90 degrees into a 1080x2400 portrait view:
        // upright image is 480x640 (3:4), scaled by max(1080/480, 2400/640) = 3.75 -> 1800x2400, cropped sideways.
        assertPoint(540f, 1200f, PreviewMapper.toView(0.5f, 0.5f, 90, 640, 480, 1080f, 2400f, mirror = false))
        // Buffer top-left -> upright top-right corner (1800, 0) minus the (1800-1080)/2 = 360 crop.
        assertPoint(1440f, 0f, PreviewMapper.toView(0f, 0f, 90, 640, 480, 1080f, 2400f, mirror = false))
    }

    @Test fun frontCameraIsMirrored() {
        // Front sensors usually report 270; the preview is mirrored afterwards.
        val p = PreviewMapper.toView(0f, 0f, 270, 640, 480, 1080f, 2400f, mirror = true)
        // upright (0,1) -> mirrored (1,1) -> (1800 - 360, 2400)
        assertPoint(1440f, 2400f, p)
    }

    @Test fun sizeScaleMatchesTheCroppedPreview() {
        assertEquals(640 * 3.75f, PreviewMapper.sizeScale(90, 640, 480, 1080f, 2400f), 0.01f)
    }
}
