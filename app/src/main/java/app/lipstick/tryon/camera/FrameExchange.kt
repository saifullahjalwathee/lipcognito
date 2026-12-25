package app.lipstick.tryon.camera

import android.graphics.Bitmap
import app.lipstick.tryon.face.FaceMask
import app.lipstick.tryon.face.LipContours

/** One camera frame together with the lips found in that same frame. */
class CameraFrame(val bitmap: Bitmap) {
    var rotationDegrees = 0
    var mirror = false
    var hasLips = false
    val lips = FloatArray(2 * LipContours.ALL.size)

    /** Left, top, right and bottom of the face, from 0 to 1 across the bitmap. */
    val face = FloatArray(4)

    /** Which parts of the face can be seen, or null to paint all of the lips. */
    var mask: FaceMask? = null

    /** How bright the bare lips are, see [app.lipstick.tryon.face.LipLight]. */
    var lipLight = 1f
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
