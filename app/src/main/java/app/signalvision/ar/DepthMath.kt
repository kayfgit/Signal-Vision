package app.signalvision.ar

/** Turns a depth-image pixel into a point in the AR world. */
object DepthMath {
    /**
     * [u], [v]: pixel in the depth image (v down). [depth]: metres along the camera's view direction.
     * fx, fy, cx, cy: camera intrinsics scaled to the depth image. [pose]: the camera's pose as a
     * column-major 4×4 matrix in ARCore's convention (x right, y up, looking along −z).
     */
    fun unproject(u: Float, v: Float, depth: Float, fx: Float, fy: Float, cx: Float, cy: Float, pose: FloatArray): Vec3 {
        val x = depth * (u - cx) / fx
        val y = -depth * (v - cy) / fy
        val z = -depth
        return Vec3(
            pose[0] * x + pose[4] * y + pose[8] * z + pose[12],
            pose[1] * x + pose[5] * y + pose[9] * z + pose[13],
            pose[2] * x + pose[6] * y + pose[10] * z + pose[14]
        )
    }

    /**
     * The world point at screen position ([ndcX], [ndcY]) (OpenGL normalised coordinates, −1..1, y up)
     * whose surface is [depth] metres along the camera's view direction, for the camera [pose] and
     * projection [proj] (both column-major, as ARCore gives them). The glow shader in
     * BackgroundRenderer does the same per pixel: keep the two in step.
     */
    fun fromScreen(ndcX: Float, ndcY: Float, depth: Float, pose: FloatArray, proj: FloatArray): Vec3 {
        val x = depth * (ndcX + proj[8]) / proj[0]
        val y = depth * (ndcY + proj[9]) / proj[5]
        val z = -depth
        return Vec3(
            pose[0] * x + pose[4] * y + pose[8] * z + pose[12],
            pose[1] * x + pose[5] * y + pose[9] * z + pose[13],
            pose[2] * x + pose[6] * y + pose[10] * z + pose[14]
        )
    }
}
