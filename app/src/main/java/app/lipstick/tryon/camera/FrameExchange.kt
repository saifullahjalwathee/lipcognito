package app.lipstick.tryon.camera

import android.graphics.Bitmap
import app.lipstick.tryon.face.Face

/** One picture, from the camera or the gallery, together with the faces found in that same picture. */
class CameraFrame(val bitmap: Bitmap) {
    /** The clockwise turn that makes the picture upright. */
    var rotationDegrees = 0
    var mirror = false
    var faces = emptyList<Face>()
    var copyNs = 0L
    var trackNs = 0L
}

/**
 * Hands finished frames from the camera thread to the drawing thread, keeping only the newest.
 *
 * Frames are reused because each bitmap is several megabytes. At most three exist: one being
 * tracked, one waiting and one being drawn.
 */
class FrameExchange {
    private val free = ArrayDeque<CameraFrame>()
    private var pending: CameraFrame? = null

    /** Called when a frame is ready to draw. */
    @Volatile var onFrameReady: () -> Unit = {}

    @Synchronized
    fun obtain(width: Int, height: Int): CameraFrame {
        while (free.isNotEmpty()) {
            val frame = free.removeFirst()
            if (frame.bitmap.width == width && frame.bitmap.height == height) return frame
        }
        return CameraFrame(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
    }

    fun publish(frame: CameraFrame) {
        synchronized(this) {
            pending?.let(free::addLast)
            pending = frame
        }
        onFrameReady()
    }

    /** Takes the newest frame, or null if it was already drawn. Return it with [recycle]. */
    @Synchronized
    fun take(): CameraFrame? = pending.also { pending = null }

    @Synchronized
    fun recycle(frame: CameraFrame) {
        free.addLast(frame)
    }
}
