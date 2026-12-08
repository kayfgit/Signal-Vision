package app.signalvision.detect

/**
 * Maps a point from the camera analysis buffer onto the on-screen preview.
 *
 * - The buffer is in sensor orientation; CameraX reports how many degrees clockwise it must be
 *   rotated to be upright.
 * - The front-camera preview is mirrored (like a mirror/selfie view), so x flips after rotating.
 * - The preview fills the view and crops the overflow, keeping the centre ("fill center").
 */
object PreviewMapper {

    /** Rotates a normalised point clockwise by [rotationDegrees] (0, 90, 180 or 270). */
    fun toUpright(x: Float, y: Float, rotationDegrees: Int): Pair<Float, Float> = when (((rotationDegrees % 360) + 360) % 360) {
        90 -> (1f - y) to x
        180 -> (1f - x) to (1f - y)
        270 -> y to (1f - x)
        else -> x to y
    }

    /**
     * @param bufferWidth width of the analysis buffer as delivered (before rotation)
     * @param bufferHeight height of the analysis buffer as delivered
     * @return the point in view pixels
     */
    fun toView(
        x: Float,
        y: Float,
        rotationDegrees: Int,
        bufferWidth: Int,
        bufferHeight: Int,
        viewWidth: Float,
        viewHeight: Float,
        mirror: Boolean
    ): Pair<Float, Float> {
        var (ux, uy) = toUpright(x, y, rotationDegrees)
        if (mirror) ux = 1f - ux
        val sideways = rotationDegrees % 180 != 0
        val imageW = (if (sideways) bufferHeight else bufferWidth).toFloat()
        val imageH = (if (sideways) bufferWidth else bufferHeight).toFloat()
        val scale = maxOf(viewWidth / imageW, viewHeight / imageH)
        val offsetX = (viewWidth - imageW * scale) / 2f
        val offsetY = (viewHeight - imageH * scale) / 2f
        return (ux * imageW * scale + offsetX) to (uy * imageH * scale + offsetY)
    }

    /** Scale factor from buffer-width fractions to view pixels (for drawing spot sizes). */
    fun sizeScale(rotationDegrees: Int, bufferWidth: Int, bufferHeight: Int, viewWidth: Float, viewHeight: Float): Float {
        val sideways = rotationDegrees % 180 != 0
        val imageW = (if (sideways) bufferHeight else bufferWidth).toFloat()
        val imageH = (if (sideways) bufferWidth else bufferHeight).toFloat()
        return bufferWidth * maxOf(viewWidth / imageW, viewHeight / imageH)
    }
}
