package app.signalvision.ui.ar

import android.opengl.GLES20
import android.opengl.Matrix
import app.signalvision.ar.Glow
import app.signalvision.ar.SurfaceCloud
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Draws the surface dots as round GL points. The dots themselves are invisible: only the ones near
 * the strongest expected signal light up (see [Glow], mirrored in the shader), glowing brightest at
 * the peak and fading around it, so the lit patch marks where the signal comes from. Newly mapped
 * dots flash faintly for a moment, so you can see the room being scanned.
 */
internal class PointCloudRenderer(private val cloud: SurfaceCloud) {
    private var program = 0
    private var posAttrib = 0
    private var levelAttrib = 0
    private var birthAttrib = 0
    private var viewProjUniform = 0
    private var scaleUniform = 0
    private var peakUniform = 0
    private var timeUniform = 0
    private var falloffUniform = 0
    private var posBuffer = 0
    private var levelBuffer = 0
    private var birthBuffer = 0
    private val viewProj = FloatArray(16)

    /** Strongest level of any dot, recomputed whenever levels change. */
    private var peak = SurfaceCloud.UNKNOWN

    private val posStaging = ByteBuffer.allocateDirect(cloud.capacity * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val floatStaging = ByteBuffer.allocateDirect(cloud.capacity * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Call on the GL thread once the surface exists (again after the context is recreated). */
    fun create() {
        program = link(VERTEX, FRAGMENT)
        posAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        levelAttrib = GLES20.glGetAttribLocation(program, "a_Level")
        birthAttrib = GLES20.glGetAttribLocation(program, "a_Birth")
        viewProjUniform = GLES20.glGetUniformLocation(program, "u_ViewProj")
        scaleUniform = GLES20.glGetUniformLocation(program, "u_PointScale")
        peakUniform = GLES20.glGetUniformLocation(program, "u_Peak")
        timeUniform = GLES20.glGetUniformLocation(program, "u_Time")
        falloffUniform = GLES20.glGetUniformLocation(program, "u_Falloff")
        val ids = IntArray(3)
        GLES20.glGenBuffers(3, ids, 0)
        posBuffer = ids[0]
        levelBuffer = ids[1]
        birthBuffer = ids[2]
        allocate(posBuffer, cloud.capacity * 3 * 4)
        allocate(levelBuffer, cloud.capacity * 4)
        allocate(birthBuffer, cloud.capacity * 4)
        // New buffers are empty: upload everything again.
        reuploadAll = true
    }

    private fun allocate(buffer: Int, bytes: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bytes, null, GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private var reuploadAll = true

    fun draw(view: FloatArray, proj: FloatArray, viewportHeight: Int, timeSec: Float) {
        upload()
        if (cloud.count == 0) return
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(viewProjUniform, 1, false, viewProj, 0)
        // Pixel size of a DOT_SIZE_M dot 1 m away; the shader divides by distance.
        GLES20.glUniform1f(scaleUniform, DOT_SIZE_M * proj[5] * viewportHeight / 2f)
        GLES20.glUniform1f(peakUniform, peak)
        GLES20.glUniform1f(timeUniform, timeSec)
        GLES20.glUniform1f(falloffUniform, Glow.FALLOFF_DB)
        GLES20.glEnable(GLES20.GL_BLEND)
        // Additive: overlapping lit dots add up and bloom like light on the wall.
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        bind(posBuffer, posAttrib, 3)
        bind(levelBuffer, levelAttrib, 1)
        bind(birthBuffer, birthAttrib, 1)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, cloud.count)
        GLES20.glDisableVertexAttribArray(posAttrib)
        GLES20.glDisableVertexAttribArray(levelAttrib)
        GLES20.glDisableVertexAttribArray(birthAttrib)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun bind(buffer: Int, attrib: Int, size: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer)
        GLES20.glVertexAttribPointer(attrib, size, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glEnableVertexAttribArray(attrib)
    }

    private fun upload() {
        val posFrom = if (reuploadAll) 0 else cloud.positionsUploaded
        val (sFrom, sTo) = if (reuploadAll) 0 to cloud.count else cloud.dirtyFrom to cloud.dirtyTo
        reuploadAll = false
        if (posFrom < cloud.count) {
            val n = cloud.count - posFrom
            posStaging.clear()
            posStaging.put(cloud.positions, posFrom * 3, n * 3)
            posStaging.flip()
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posBuffer)
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, posFrom * 3 * 4, n * 3 * 4, posStaging)
            // Birth times are written once, with the positions.
            floatStaging.clear()
            floatStaging.put(cloud.births, posFrom, n)
            floatStaging.flip()
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, birthBuffer)
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, posFrom * 4, n * 4, floatStaging)
        }
        if (sFrom < sTo) {
            floatStaging.clear()
            floatStaging.put(cloud.levels, sFrom, sTo - sFrom)
            floatStaging.flip()
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, levelBuffer)
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, sFrom * 4, (sTo - sFrom) * 4, floatStaging)
            peak = cloud.peakLevel()
        } else if (cloud.count == 0) {
            peak = SurfaceCloud.UNKNOWN
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        cloud.markUploaded()
    }

    private companion object {
        const val DOT_SIZE_M = 0.022f

        // UNKNOWN is -999 dBm: anything below -500 has no level.
        const val VERTEX = """
            uniform mat4 u_ViewProj;
            uniform float u_PointScale;
            uniform float u_Peak;
            uniform float u_Time;
            uniform float u_Falloff;
            attribute vec3 a_Position;
            attribute float a_Level;
            attribute float a_Birth;
            varying vec4 v_Color;
            void main() {
                float g = 0.0;
                if (a_Level > -500.0 && u_Peak > -500.0) {
                    float t = clamp(1.0 - (u_Peak - a_Level) / u_Falloff, 0.0, 1.0);
                    g = t * t * (3.0 - 2.0 * t);
                }
                float age = u_Time - a_Birth;
                float flash = age < 1.2 ? 0.35 * (1.0 - age / 1.2) : 0.0;
                float pulse = 0.8 + 0.2 * sin(u_Time * 4.0 - g * 3.0);
                float a = max(g * pulse, flash);
                if (a < 0.01) {
                    // Invisible: move it outside the screen so it costs nothing to draw.
                    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                    gl_PointSize = 1.0;
                    v_Color = vec4(0.0);
                    return;
                }
                gl_Position = u_ViewProj * vec4(a_Position, 1.0);
                vec3 pale = vec3(0.80, 0.88, 0.95);
                vec3 cyan = vec3(0.39, 0.82, 1.0);
                vec3 green = vec3(0.19, 0.82, 0.35);
                vec3 yellow = vec3(1.0, 0.84, 0.04);
                vec3 c;
                if (g <= 0.0) c = pale;
                else if (g < 0.5) c = mix(cyan, green, g * 2.0);
                else c = mix(green, yellow, (g - 0.5) * 2.0);
                c = mix(c, vec3(1.0), smoothstep(0.85, 1.0, g) * 0.6); // white-hot core
                v_Color = vec4(c, a);
                float w = max(gl_Position.w, 0.05);
                gl_PointSize = clamp(u_PointScale * (1.0 + 1.6 * g) / w, 1.5, 30.0);
            }
        """

        const val FRAGMENT = """
            precision mediump float;
            varying vec4 v_Color;
            void main() {
                vec2 p = gl_PointCoord - vec2(0.5);
                float r = dot(p, p) * 4.0;
                if (r > 1.0) discard;
                gl_FragColor = vec4(v_Color.rgb, v_Color.a * (1.0 - r) * (1.0 - r));
            }
        """
    }
}
