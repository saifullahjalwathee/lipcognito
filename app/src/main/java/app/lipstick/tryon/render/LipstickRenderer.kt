package app.lipstick.tryon.render

import android.opengl.GLES30.GL_COLOR_BUFFER_BIT
import android.opengl.GLES30.glClear
import android.opengl.GLES30.glClearColor
import android.opengl.GLSurfaceView
import app.lipstick.tryon.camera.FrameExchange
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.perf.FrameStats
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Draws each camera frame with the lips found in that same frame, so the two never drift apart. */
class LipstickRenderer(
    private val frames: FrameExchange,
    private val stats: FrameStats,
    private val showOutline: Boolean,
) : GLSurfaceView.Renderer {
    /** The lipstick to show, or null for bare lips. */
    @Volatile var look: Look? = null

    private lateinit var painter: FramePainter
    private var viewWidth = 1
    private var viewHeight = 1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Everything from an earlier OpenGL context is gone, so start over.
        painter = FramePainter()
        glClearColor(0f, 0f, 0f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val start = System.nanoTime()
        val frame = frames.take()
        if (frame != null) painter.load(frame)

        glClear(GL_COLOR_BUFFER_BIT)
        if (painter.hasFrame) painter.draw(viewWidth, viewHeight, look, showOutline)

        if (frame != null) {
            val end = System.nanoTime()
            val visible = if (frame.hasLips) frame.mask?.visibleLips(frame.lips) ?: 1f else 0f
            stats.record(end, frame.copyNs, frame.trackNs, end - start, frame.hasLips, visible)
            frames.recycle(frame)
        }
    }
}
