package app.signalvision.ui.ar

import android.opengl.GLES20
import android.opengl.Matrix
import app.signalvision.ar.SurfaceCloud
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Draws the surface dots as round GL points, coloured by signal strength in the shader: pale when
 * unknown or weak, through cyan and green to yellow when strong. Dots shrink with distance like real
 * paint on the walls would.
 */
internal class PointCloudRenderer(private val cloud: SurfaceCloud) {
    private var program = 0
    private var posAttrib = 0
    private var strengthAttrib = 0
    private var viewProjUniform = 0
    private var scaleUniform = 0
    private var posBuffer = 0
    private var strengthBuffer = 0
    private val viewProj = FloatArray(16)

    private val posStaging = ByteBuffer.allocateDirect(cloud.capacity * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val strengthStaging = ByteBuffer.allocateDirect(cloud.capacity * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Call on the GL thread once the surface exists (again after the context is recreated). */
    fun create() {
        program = link(VERTEX, FRAGMENT)
        posAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        strengthAttrib = GLES20.glGetAttribLocation(program, "a_Strength")
        viewProjUniform = GLES20.glGetUniformLocation(program, "u_ViewProj")
        scaleUniform = GLES20.glGetUniformLocation(program, "u_PointScale")
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        posBuffer = ids[0]
        strengthBuffer = ids[1]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posBuffer)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cloud.capacity * 3 * 4, null, GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, strengthBuffer)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cloud.capacity * 4, null, GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        // New buffers are empty: upload everything again.
        reuploadAll = true
    }

    private var reuploadAll = true

    fun draw(view: FloatArray, proj: FloatArray, viewportHeight: Int) {
        upload()
        if (cloud.count == 0) return
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(viewProjUniform, 1, false, viewProj, 0)
        // Pixel size of a DOT_SIZE_M dot 1 m away; the shader divides by distance.
        GLES20.glUniform1f(scaleUniform, DOT_SIZE_M * proj[5] * viewportHeight / 2f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posBuffer)
        GLES20.glVertexAttribPointer(posAttrib, 3, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glEnableVertexAttribArray(posAttrib)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, strengthBuffer)
        GLES20.glVertexAttribPointer(strengthAttrib, 1, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glEnableVertexAttribArray(strengthAttrib)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, cloud.count)
        GLES20.glDisableVertexAttribArray(posAttrib)
        GLES20.glDisableVertexAttribArray(strengthAttrib)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun upload() {
        val posFrom = if (reuploadAll) 0 else cloud.positionsUploaded
        val (sFrom, sTo) = if (reuploadAll) 0 to cloud.count else cloud.dirtyFrom to cloud.dirtyTo
        reuploadAll = false
        if (posFrom < cloud.count) {
            posStaging.clear()
            posStaging.put(cloud.positions, posFrom * 3, (cloud.count - posFrom) * 3)
            posStaging.flip()
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posBuffer)
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, posFrom * 3 * 4, (cloud.count - posFrom) * 3 * 4, posStaging)
        }
        if (sFrom < sTo) {
            strengthStaging.clear()
            strengthStaging.put(cloud.strengths, sFrom, sTo - sFrom)
            strengthStaging.flip()
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, strengthBuffer)
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, sFrom * 4, (sTo - sFrom) * 4, strengthStaging)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        cloud.markUploaded()
    }

    private companion object {
        const val DOT_SIZE_M = 0.022f

        const val VERTEX = """
            uniform mat4 u_ViewProj;
            uniform float u_PointScale;
            attribute vec3 a_Position;
            attribute float a_Strength;
            varying vec4 v_Color;
            void main() {
                gl_Position = u_ViewProj * vec4(a_Position, 1.0);
                vec3 pale = vec3(0.80, 0.88, 0.95);
                vec3 cyan = vec3(0.0, 0.94, 1.0);
                vec3 green = vec3(0.02, 1.0, 0.63);
                vec3 yellow = vec3(0.99, 0.93, 0.04);
                float s = a_Strength;
                vec3 c;
                float a;
                if (s < 0.0) {
                    c = pale;
                    a = 0.30;
                    s = 0.0;
                } else {
                    if (s < 0.33) c = mix(pale, cyan, s / 0.33);
                    else if (s < 0.66) c = mix(cyan, green, (s - 0.33) / 0.33);
                    else c = mix(green, yellow, (s - 0.66) / 0.34);
                    a = 0.45 + 0.55 * s;
                }
                v_Color = vec4(c, a);
                float w = max(gl_Position.w, 0.05);
                gl_PointSize = clamp(u_PointScale * (1.0 + 0.7 * s) / w, 1.5, 22.0);
            }
        """

        const val FRAGMENT = """
            precision mediump float;
            varying vec4 v_Color;
            void main() {
                vec2 p = gl_PointCoord - vec2(0.5);
                float r = dot(p, p) * 4.0;
                if (r > 1.0) discard;
                gl_FragColor = vec4(v_Color.rgb, v_Color.a * (1.0 - r * r));
            }
        """
    }
}
