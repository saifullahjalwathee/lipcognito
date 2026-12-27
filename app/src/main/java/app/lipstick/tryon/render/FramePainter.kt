package app.lipstick.tryon.render

import android.opengl.GLES30.*
import android.opengl.GLUtils
import app.lipstick.tryon.camera.CameraFrame
import app.lipstick.tryon.face.Face
import app.lipstick.tryon.face.FaceMask
import app.lipstick.tryon.face.LipContours
import app.lipstick.tryon.face.LipMesh
import app.lipstick.tryon.model.Look
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.log2
import kotlin.math.pow

/** Where to draw, in pixels from the bottom left of the view, which is how OpenGL counts. */
class Viewport(val left: Int, val bottom: Int, val width: Int, val height: Int)

/**
 * Draws a frame and its lipstick into whatever OpenGL is currently rendering to. The live view and
 * saved photos both use this, so they look the same. Create and use it on one OpenGL thread.
 */
class FramePainter {
    private val cameraProgram = buildProgram(VERTEX_SHADER, CAMERA_SHADER)
    private val lipstickProgram = buildProgram(VERTEX_SHADER, LIPSTICK_SHADER)
    private val outlineProgram = buildProgram(VERTEX_SHADER, OUTLINE_SHADER)
    private var texture = 0
    private var width = 0
    private var height = 0
    private var shrinks = false

    // Kept so the last frame can be drawn again when the view refreshes without a new one.
    private var rotationDegrees = 0
    private var mirror = false
    private var faces = emptyList<Face>()

    /** What drawing one face needs. The first face uses the first of these, and so on. */
    private class Slot {
        val mesh = LipMesh()
        val meshBuffer = floatBuffer(mesh.vertices.size)
        val outline = floatBuffer(2 * LipContours.ALL.size)
        var maskTexture = 0
        var maskPixels: ByteArray? = null // what the texture holds
    }

    private val slots = ArrayList<Slot>()
    private val corners = floatBuffer(8).apply {
        put(floatArrayOf(0f, 0f, 0f, 1f, 1f, 0f, 1f, 1f)).rewind()
    }

    val hasFrame get() = texture != 0

    /**
     * Copies [frame] to the GPU. The frame can be reused afterwards. [shrinks] prepares it for being
     * drawn much smaller than it is, which would otherwise look jagged.
     */
    fun load(frame: CameraFrame, shrinks: Boolean = false) {
        val bitmap = frame.bitmap
        if (bitmap.width != width || bitmap.height != height || shrinks != this.shrinks) {
            clear()
            val levels = if (shrinks) log2(maxOf(bitmap.width, bitmap.height).toFloat()).toInt() + 1 else 1
            texture = createTexture(bitmap.width, bitmap.height, levels = levels)
            width = bitmap.width
            height = bitmap.height
            this.shrinks = shrinks
        }
        glBindTexture(GL_TEXTURE_2D, texture)
        GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, bitmap)
        if (shrinks) glGenerateMipmap(GL_TEXTURE_2D)
        rotationDegrees = frame.rotationDegrees
        mirror = frame.mirror
        faces = frame.faces
        faces.forEachIndexed { i, face ->
            if (i == slots.size) slots += Slot()
            slots[i].load(face)
        }
    }

    /** Forgets the frame, so nothing is drawn until the next one. */
    fun clear() {
        if (texture != 0) glDeleteTextures(1, intArrayOf(texture), 0)
        texture = 0
        width = 0
        height = 0
    }

    private fun Slot.load(face: Face) {
        mesh.update(face.lips, width, height)
        meshBuffer.clear()
        meshBuffer.put(mesh.vertices).rewind()
        outline.clear()
        outline.put(face.lips).rewind()

        val pixels = face.mask?.pixels
        if (pixels == null || pixels === maskPixels) return
        maskPixels = pixels
        if (maskTexture == 0) maskTexture = createTexture(FaceMask.SIZE, FaceMask.SIZE, GL_R8)
        glBindTexture(GL_TEXTURE_2D, maskTexture)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexSubImage2D(
            GL_TEXTURE_2D, 0, 0, 0, FaceMask.SIZE, FaceMask.SIZE, GL_RED, GL_UNSIGNED_BYTE,
            ByteBuffer.wrap(pixels),
        )
    }

    /**
     * Fills [view] with the frame, or with [fit] shows all of it. [flip] turns the picture upside
     * down, which is how OpenGL hands back pixels it is asked for.
     */
    fun draw(view: Viewport, look: Look?, showOutline: Boolean = false, fit: Boolean = false, flip: Boolean = false) {
        val frameToClip = FrameTransform.frameToClip(
            width, height, rotationDegrees, mirror, view.width, view.height, fit,
        )
        if (flip) for (i in 1..7 step 3) frameToClip[i] = -frameToClip[i]
        glViewport(view.left, view.bottom, view.width, view.height)
        glBindTexture(GL_TEXTURE_2D, texture)
        glEnableVertexAttribArray(POSITION)

        use(cameraProgram, frameToClip)
        glVertexAttribPointer(POSITION, 2, GL_FLOAT, false, 0, corners)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)

        if (faces.isNotEmpty() && look != null && look.intensity > 0) drawLipstick(look, frameToClip)
        if (faces.isNotEmpty() && showOutline) {
            use(outlineProgram, frameToClip)
            glLineWidth(3f)
            for (i in faces.indices) {
                glVertexAttribPointer(POSITION, 2, GL_FLOAT, false, 0, slots[i].outline)
                glDrawArrays(GL_LINE_LOOP, 0, LipContours.SIZE)
                glDrawArrays(GL_LINE_LOOP, LipContours.SIZE, LipContours.SIZE)
            }
        }
    }

    private fun drawLipstick(look: Look, frameToClip: FloatArray) {
        use(lipstickProgram, frameToClip)
        val rgb = look.rgb
        glUniform3f(
            glGetUniformLocation(lipstickProgram, "uShade"),
            linear(rgb shr 16), linear(rgb shr 8), linear(rgb),
        )
        glUniform1f(glGetUniformLocation(lipstickProgram, "uIntensity"), look.intensity)
        faces.forEachIndexed { i, face -> slots[i].draw(face) }
    }

    private fun Slot.draw(face: Face) {
        glUniform1f(glGetUniformLocation(lipstickProgram, "uLipLight"), face.lipLight)
        val mask = face.mask
        glUniform1f(glGetUniformLocation(lipstickProgram, "uHasMask"), if (mask == null) 0f else 1f)
        if (mask != null) {
            glUniformMatrix3fv(
                glGetUniformLocation(lipstickProgram, "uFrameToMask"), 1, false, mask.frameToMask, 0,
            )
            glUniform1i(glGetUniformLocation(lipstickProgram, "uMask"), 1)
            glActiveTexture(GL_TEXTURE1)
            glBindTexture(GL_TEXTURE_2D, maskTexture)
            glActiveTexture(GL_TEXTURE0)
        }

        val stride = 4 * LipMesh.FLOATS_PER_VERTEX
        glVertexAttribPointer(POSITION, 2, GL_FLOAT, false, stride, meshBuffer.position(0))
        glEnableVertexAttribArray(COVERAGE)
        glVertexAttribPointer(COVERAGE, 2, GL_FLOAT, false, stride, meshBuffer.position(2))
        for (band in 0 until LipMesh.BANDS) {
            glDrawArrays(GL_TRIANGLE_STRIP, band * LipMesh.VERTICES_PER_BAND, LipMesh.VERTICES_PER_BAND)
        }
        glDisableVertexAttribArray(COVERAGE)
        meshBuffer.position(0)
    }

    private fun use(program: Int, frameToClip: FloatArray) {
        glUseProgram(program)
        glUniformMatrix3fv(glGetUniformLocation(program, "uFrameToClip"), 1, false, frameToClip, 0)
    }

    companion object {
        private const val POSITION = 0
        private const val COVERAGE = 1

        private const val VERTEX_SHADER = """#version 300 es
            layout(location = 0) in vec2 aPosition;
            layout(location = 1) in vec2 aCoverage;
            uniform mat3 uFrameToClip;
            out vec2 vPosition;
            out vec2 vCoverage;
            void main() {
                vPosition = aPosition;
                vCoverage = aCoverage;
                gl_Position = vec4((uFrameToClip * vec3(aPosition, 1.0)).xy, 0.0, 1.0);
            }"""

        private const val CAMERA_SHADER = """#version 300 es
            precision mediump float;
            uniform sampler2D uCamera;
            in highp vec2 vPosition;
            out vec4 color;
            void main() { color = vec4(texture(uCamera, vPosition).rgb, 1.0); }"""

        // Works in linear light, where adding and scaling behave as they do for real light. Shadows
        // and mid-tones shade the pigment; highlights are added back on top, uncoloured, because
        // shine on real lipstick has the colour of the lamp and not of the lipstick.
        private const val LIPSTICK_SHADER = """#version 300 es
            precision highp float;
            uniform sampler2D uCamera;
            uniform vec3 uShade;
            uniform float uIntensity;
            uniform float uLipLight;
            uniform sampler2D uMask;
            uniform mat3 uFrameToMask;
            uniform float uHasMask;
            in vec2 vPosition;
            in vec2 vCoverage; // how strongly to colour, and how likely teeth are here
            out vec4 color;
            void main() {
                vec3 bare = pow(texture(uCamera, vPosition).rgb, vec3(2.2));
                // 1.0 is as bright as these lips usually are.
                float light = dot(bare, vec3(0.2126, 0.7152, 0.0722)) / uLipLight;

                // The outline can be a pixel or two out, so also spare what is clearly not lip:
                // teeth are bright and pale, the inside of the mouth is very dark.
                float high = max(bare.r, max(bare.g, bare.b));
                float low = min(bare.r, min(bare.g, bare.b));
                float paleness = 1.0 - smoothstep(0.30, 0.50, (high - low) / max(high, 0.0001));
                float teeth = smoothstep(1.4, 2.2, light) * paleness * smoothstep(0.6, 1.0, vCoverage.y);
                float mouth = 1.0 - smoothstep(0.08, 0.25, light);
                float cover = vCoverage.x * uIntensity * (1.0 - teeth) * (1.0 - mouth);

                // Leave hands, cups and anything else in front of the lips alone.
                float face = texture(uMask, (uFrameToMask * vec3(vPosition, 1.0)).xy).r;
                cover *= mix(1.0, smoothstep(0.35, 0.65, face), uHasMask);

                // In a dim room the lipstick must dim too, or it would seem to glow.
                float exposure = clamp(pow(uLipLight / 0.16, 0.4), 0.5, 1.3);
                float shading = light < 1.0 ? light : 1.0 + 0.5 * (light - 1.0);
                float shine = 0.5 * uLipLight * max(light - 1.6, 0.0);
                vec3 painted = uShade * exposure * min(shading, 1.5) + shine;
                color = vec4(pow(clamp(mix(bare, painted, cover), 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
            }"""

        private const val OUTLINE_SHADER = """#version 300 es
            precision mediump float;
            out vec4 color;
            void main() { color = vec4(0.2, 1.0, 0.5, 1.0); }"""

        private fun linear(channel: Int) = ((channel and 0xFF) / 255f).pow(2.2f)

        private fun floatBuffer(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(4 * size).order(ByteOrder.nativeOrder()).asFloatBuffer()

        /** With more than one of [levels], smaller copies are kept for drawing it smaller. */
        fun createTexture(width: Int, height: Int, format: Int = GL_RGBA8, levels: Int = 1): Int {
            val id = IntArray(1)
            glGenTextures(1, id, 0)
            glBindTexture(GL_TEXTURE_2D, id[0])
            glTexStorage2D(GL_TEXTURE_2D, levels, format, width, height)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, if (levels > 1) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            return id[0]
        }

        private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
            val shaders = listOf(
                GL_VERTEX_SHADER to vertexSource,
                GL_FRAGMENT_SHADER to fragmentSource,
            ).map { (type, source) ->
                val shader = glCreateShader(type)
                glShaderSource(shader, source)
                glCompileShader(shader)
                val ok = IntArray(1)
                glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0)
                check(ok[0] == GL_TRUE) { "Shader did not compile: ${glGetShaderInfoLog(shader)}" }
                shader
            }
            val program = glCreateProgram()
            shaders.forEach { glAttachShader(program, it) }
            glLinkProgram(program)
            val ok = IntArray(1)
            glGetProgramiv(program, GL_LINK_STATUS, ok, 0)
            check(ok[0] == GL_TRUE) { "Shaders did not link: ${glGetProgramInfoLog(program)}" }
            shaders.forEach(::glDeleteShader)
            return program
        }
    }
}
