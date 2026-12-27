package app.lipstick.tryon.render

import android.opengl.GLES30.GL_COLOR_BUFFER_BIT
import android.opengl.GLES30.glClear
import android.opengl.GLES30.glClearColor
import android.opengl.GLSurfaceView
import app.lipstick.tryon.camera.CameraFrame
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

    /** A picture to show instead of the camera, or null. */
    @Volatile var picture: CameraFrame? = null

    /** Room to keep free above and below [picture], so the controls do not cover it. */
    @Volatile var topInset = 0
    @Volatile var bottomInset = 0

    private lateinit var painter: FramePainter
    private var loadedPicture: CameraFrame? = null
    private var viewWidth = 1
    private var viewHeight = 1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Everything from an earlier OpenGL context is gone, so start over.
        painter = FramePainter()
        loadedPicture = null
        glClearColor(0f, 0f, 0f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val start = System.nanoTime()
        glClear(GL_COLOR_BUFFER_BIT)
        val picture = picture
        val frame = frames.take()
        if (picture != null) {
            // The camera may still hand over a last frame while it stops.
            frame?.let(frames::recycle)
            drawPicture(picture)
            return
        }
        if (loadedPicture != null) {
            loadedPicture = null
            painter.clear()
        }
        if (frame != null) painter.load(frame)
        if (painter.hasFrame) painter.draw(Viewport(0, 0, viewWidth, viewHeight), look, showOutline)

        if (frame != null) {
            val end = System.nanoTime()
            val visible = frame.faces.map { it.mask?.visibleLips(it.lips) ?: 1f }
            stats.record(
                end, frame.copyNs, frame.trackNs, end - start, visible.isNotEmpty(),
                if (visible.isEmpty()) 0f else visible.average().toFloat(),
            )
            frames.recycle(frame)
        }
    }

    private fun drawPicture(picture: CameraFrame) {
        if (picture !== loadedPicture) {
            painter.load(picture, shrinks = true)
            loadedPicture = picture
        }
        val height = maxOf(1, viewHeight - topInset - bottomInset)
        painter.draw(Viewport(0, bottomInset, viewWidth, height), look, showOutline, fit = true)
    }
}
