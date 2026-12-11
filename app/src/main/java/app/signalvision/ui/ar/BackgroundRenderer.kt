package app.signalvision.ui.ar

import android.opengl.GLES11Ext
import android.opengl.GLES20
import app.signalvision.locate.Heat
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Draws ARCore's camera image as the background (a full-screen quad with the camera texture).
 *
 * With the glow on, the picture turns black and white and only the place the signal probably comes
 * from keeps its colour, tinted green to yellow. Each pixel is put back into the room with ARCore's
 * depth (how far away that pixel's surface is) and looked up in the locator's [Heat] map: so the shelf
 * with the router lights up, and a wall or a person in front of it stays grey, hiding it like a real
 * object would. Phones without depth assume every pixel is as far away as the source: the colour
 * then shows the direction, but nothing hides it.
 */
internal class BackgroundRenderer {
    var textureId = -1
        private set
    private var program = 0
    private var positionAttrib = 0
    private var texCoordAttrib = 0
    private val quad = floats(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val texCoords = floats(FloatArray(8))

    private var depthTexture = 0
    private var heatTexture = 0
    private var depthWidth = 0
    private var depthHeight = 0
    private var hasDepth = false
    private var uploadedHeat: Heat? = null
    private var packed: ByteBuffer? = null

    private val uniforms = HashMap<String, Int>()

    /** Call on the GL thread once the surface exists. */
    fun create() {
        val ids = IntArray(3)
        GLES20.glGenTextures(3, ids, 0)
        textureId = ids[0]
        depthTexture = ids[1]
        heatTexture = ids[2]
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, textureId)
        clampAndFilter(target, GLES20.GL_LINEAR)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
        // Depth is split over two bytes: blending neighbours would mix them up, so the shader blends itself.
        clampAndFilter(GLES20.GL_TEXTURE_2D, GLES20.GL_NEAREST)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heatTexture)
        clampAndFilter(GLES20.GL_TEXTURE_2D, GLES20.GL_LINEAR)
        program = link(VERTEX, FRAGMENT)
        positionAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        texCoordAttrib = GLES20.glGetAttribLocation(program, "a_TexCoord")
        uniforms.clear()
        hasDepth = false
        uploadedHeat = null
    }

    private fun clampAndFilter(target: Int, filter: Int) {
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, filter)
    }

    private fun u(name: String) = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    /**
     * Draws the camera picture. [glow] is null for the plain picture; otherwise the camera pose
     * ([pose], column-major), projection ([proj]) and what to light up.
     */
    fun draw(frame: Frame, glow: Glow?) {
        if (frame.hasDisplayGeometryChanged()) {
            quad.position(0)
            texCoords.position(0)
            // Maps the screen corners to the camera image, handling rotation and aspect-ratio crop.
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                quad,
                Coordinates2d.TEXTURE_NORMALIZED,
                texCoords
            )
        }
        if (frame.timestamp == 0L) return // no camera image yet
        quad.position(0)
        texCoords.position(0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(u("sTexture"), 0)

        val heat = glow?.heat
        if (glow != null && heat != null) {
            if (glow.useDepth) updateDepth(frame) else hasDepth = false
            if (heat !== uploadedHeat) uploadHeat(heat)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
            GLES20.glUniform1i(u("uDepth"), 1)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heatTexture)
            GLES20.glUniform1i(u("uHeat"), 2)
            GLES20.glUniform1f(u("uMode"), 1f)
            GLES20.glUniform1f(u("uHasDepth"), if (hasDepth) 1f else 0f)
            GLES20.glUniform2f(u("uDepthTexel"), 1f / depthWidth.coerceAtLeast(1), 1f / depthHeight.coerceAtLeast(1))
            GLES20.glUniformMatrix4fv(u("uPose"), 1, false, glow.pose, 0)
            GLES20.glUniform4f(u("uProj"), glow.proj[0], glow.proj[5], glow.proj[8], glow.proj[9])
            GLES20.glUniform2f(u("uHeatOrigin"), heat.x0, heat.z0)
            GLES20.glUniform2f(u("uHeatSize"), heat.nx * heat.cellM, heat.nz * heat.cellM)
            GLES20.glUniform2f(u("uHeight"), heat.heightY, heat.heightSdM)
            GLES20.glUniform1f(u("uFallbackDepth"), glow.fallbackDepthM)
            GLES20.glUniform1f(u("uTime"), glow.timeSec)
        } else {
            // No estimate yet: black and white with the glow on (nothing to colour), else the plain picture.
            GLES20.glUniform1f(u("uMode"), if (glow != null) 0.5f else 0f)
        }

        GLES20.glVertexAttribPointer(positionAttrib, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glVertexAttribPointer(texCoordAttrib, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glEnableVertexAttribArray(positionAttrib)
        GLES20.glEnableVertexAttribArray(texCoordAttrib)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionAttrib)
        GLES20.glDisableVertexAttribArray(texCoordAttrib)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    /** This frame's depth image (millimetres, 16 bits) into a two-byte texture. Keeps the last one if none. */
    private fun updateDepth(frame: Frame) {
        val image = try {
            frame.acquireDepthImage16Bits()
        } catch (_: NotYetAvailableException) {
            return
        } catch (_: IllegalStateException) {
            hasDepth = false // depth not enabled on this session
            return
        }
        image.use { img ->
            val w = img.width
            val h = img.height
            val plane = img.planes[0]
            val row = w * 2
            val src = plane.buffer
            val data = if (plane.rowStride == row && plane.pixelStride == 2) {
                src
            } else {
                // Padded rows: copy them tightly.
                val dst = packed?.takeIf { it.capacity() >= row * h }
                    ?: ByteBuffer.allocateDirect(row * h).order(ByteOrder.nativeOrder()).also { packed = it }
                dst.clear()
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * plane.rowStride + x * plane.pixelStride
                        dst.put(src.get(i))
                        dst.put(src.get(i + 1))
                    }
                }
                dst.flip()
                dst
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 2)
            val format = GLES20.GL_LUMINANCE_ALPHA
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, data)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
            depthWidth = w
            depthHeight = h
            hasDepth = true
        }
    }

    private fun uploadHeat(heat: Heat) {
        val buf = ByteBuffer.allocateDirect(heat.levels.size).order(ByteOrder.nativeOrder())
        buf.put(heat.levels).flip()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heatTexture)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        val format = GLES20.GL_LUMINANCE
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, heat.nx, heat.nz, 0, format, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        uploadedHeat = heat
    }

    /** What the glow needs for one frame. */
    class Glow(
        val heat: Heat?,
        val pose: FloatArray,
        val proj: FloatArray,
        val useDepth: Boolean,
        /** How far away to assume surfaces are where depth is unknown: about as far as the source. */
        val fallbackDepthM: Float,
        val timeSec: Float
    )

    private companion object {
        const val VERTEX = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            varying vec2 v_Ndc;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
                v_Ndc = a_Position.xy;
            }
        """

        // uMode: 0 plain picture, 0.5 black and white, 1 black and white with the glow.
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 v_TexCoord;
            varying vec2 v_Ndc;
            uniform samplerExternalOES sTexture;
            uniform sampler2D uDepth;
            uniform sampler2D uHeat;
            uniform float uMode;
            uniform float uHasDepth;
            uniform vec2 uDepthTexel;
            uniform mat4 uPose;
            uniform vec4 uProj;
            uniform vec2 uHeatOrigin;
            uniform vec2 uHeatSize;
            uniform vec2 uHeight;
            uniform float uFallbackDepth;
            uniform float uTime;

            float depthAt(vec2 uv) {
                vec4 d = texture2D(uDepth, uv);
                return (d.r * 255.0 + d.a * 65280.0) / 1000.0;
            }

            // Bilinear blend of the four nearest depth pixels, skipping holes (0 = unknown).
            float depth(vec2 uv) {
                vec2 p = uv / uDepthTexel - 0.5;
                vec2 f = fract(p);
                vec2 base = (floor(p) + 0.5) * uDepthTexel;
                float d00 = depthAt(base);
                float d10 = depthAt(base + vec2(uDepthTexel.x, 0.0));
                float d01 = depthAt(base + vec2(0.0, uDepthTexel.y));
                float d11 = depthAt(base + uDepthTexel);
                vec4 w = vec4((1.0 - f.x) * (1.0 - f.y), f.x * (1.0 - f.y), (1.0 - f.x) * f.y, f.x * f.y);
                vec4 ok = step(0.001, vec4(d00, d10, d01, d11));
                float sw = dot(w, ok);
                if (sw < 0.001) return 0.0;
                return dot(w * ok, vec4(d00, d10, d01, d11)) / sw;
            }

            void main() {
                vec4 cam = texture2D(sTexture, v_TexCoord);
                if (uMode < 0.25) {
                    gl_FragColor = cam;
                    return;
                }
                float grey = dot(cam.rgb, vec3(0.299, 0.587, 0.114));
                vec3 bw = vec3(grey * 0.8);
                if (uMode < 0.75) {
                    gl_FragColor = vec4(bw, 1.0);
                    return;
                }
                float d = uFallbackDepth;
                if (uHasDepth > 0.5) {
                    float measured = depth(v_TexCoord);
                    if (measured > 0.0) d = measured;
                }
                vec3 view = vec3(d * (v_Ndc.x + uProj.z) / uProj.x, d * (v_Ndc.y + uProj.w) / uProj.y, -d);
                vec3 world = (uPose * vec4(view, 1.0)).xyz;
                vec2 uv = (world.xz - uHeatOrigin) / uHeatSize;
                float glow = 0.0;
                if (uv.x > 0.0 && uv.x < 1.0 && uv.y > 0.0 && uv.y < 1.0) {
                    float dy = (world.y - uHeight.x) / uHeight.y;
                    glow = texture2D(uHeat, uv).r * exp(-0.5 * dy * dy);
                }
                // The most likely spot breathes gently, so it reads as alive rather than a stain.
                float peak = smoothstep(0.75, 1.0, glow);
                glow *= 1.0 - 0.15 * peak * (0.5 + 0.5 * sin(uTime * 3.0));
                vec3 tint = mix(vec3(0.19, 0.82, 0.35), vec3(1.0, 0.84, 0.04), smoothstep(0.45, 0.95, glow));
                vec3 lit = cam.rgb * 0.45 + tint * 0.75;
                gl_FragColor = vec4(mix(bw, lit, smoothstep(0.05, 0.6, glow)), 1.0);
            }
        """
    }
}
