package app.lipstick.tryon.render

import android.graphics.Bitmap
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt.EGL_OPENGL_ES3_BIT_KHR
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import app.lipstick.tryon.camera.CameraFrame
import app.lipstick.tryon.model.Look
import java.nio.ByteBuffer

/** Draws a frame with lipstick into a new, upright bitmap at the frame's full size. */
object OffscreenRenderer {
    /** Uses its own OpenGL context, so call it from any thread that does not already have one. */
    fun render(frame: CameraFrame, look: Look?): Bitmap {
        val sideways = frame.rotationDegrees % 180 != 0
        val width = if (sideways) frame.bitmap.height else frame.bitmap.width
        val height = if (sideways) frame.bitmap.width else frame.bitmap.height
        return withContext {
            val target = FramePainter.createTexture(width, height)
            val buffer = IntArray(1)
            glGenFramebuffers(1, buffer, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, buffer[0])
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0)
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                "Cannot draw a $width x $height picture"
            }
            val painter = FramePainter()
            painter.load(frame)
            painter.draw(Viewport(0, 0, width, height), look, flip = true)

            val pixels = ByteBuffer.allocateDirect(4 * width * height)
            glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            val error = glGetError()
            check(error == GL_NO_ERROR) { "OpenGL error $error" }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                .apply { copyPixelsFromBuffer(pixels) }
        }
    }

    /** Destroying the context at the end also frees every texture and program made in [block]. */
    private fun <T> withContext(block: () -> T): T {
        val display: EGLDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display, null, 0, null, 0)) { "OpenGL is unavailable" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val attributes = intArrayOf(
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE,
        )
        check(eglChooseConfig(display, attributes, 0, configs, 0, 1, IntArray(1), 0) && configs[0] != null)
        val context: EGLContext = eglCreateContext(
            display, configs[0], EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0,
        )
        // Drawing goes to a framebuffer, but a context still needs some surface to be active.
        val surface: EGLSurface = eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0,
        )
        try {
            check(eglMakeCurrent(display, surface, surface, context)) { "OpenGL could not start" }
            return block()
        } finally {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            eglDestroySurface(display, surface)
            eglDestroyContext(display, context)
            eglReleaseThread()
        }
    }
}
