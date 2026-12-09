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
}
