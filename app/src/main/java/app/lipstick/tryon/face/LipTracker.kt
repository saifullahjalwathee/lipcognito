package app.lipstick.tryon.face

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.lipstick.tryon.camera.CameraFrame
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker

/** Finds the lips in camera frames or single photos. Create, use and close it on one thread; the GPU needs that. */
class LipTracker private constructor(
    private val landmarker: FaceLandmarker,
    private val mode: RunningMode,
) : AutoCloseable {
    private var lastTimestampMs = 0L

    /**
     * Finds the face in [frame] and fills in its lips and outline. [timestampMs] only matters for
     * video, where each frame builds on the one before.
     */
    fun track(frame: CameraFrame, timestampMs: Long = 0) {
        frame.hasLips = find(frame.bitmap, frame.rotationDegrees, timestampMs, frame.lips, frame.face)
    }

    private fun find(
        bitmap: Bitmap,
        rotationDegrees: Int,
        timestampMs: Long,
        lips: FloatArray,
        outline: FloatArray,
    ): Boolean {
        val options = ImageProcessingOptions.builder().setRotationDegrees(rotationDegrees).build()
        // Never close this image: closing it recycles the bitmap, which the caller reuses.
        val image = BitmapImageBuilder(bitmap).build()
        val result = if (mode == RunningMode.VIDEO) {
            // MediaPipe rejects a timestamp that does not increase.
            lastTimestampMs = maxOf(timestampMs, lastTimestampMs + 1)
            landmarker.detectForVideo(image, options, lastTimestampMs)
        } else {
            landmarker.detect(image, options)
        }
        val face = result.faceLandmarks().firstOrNull() ?: return false
        LipContours.ALL.forEachIndexed { i, point ->
            lips[2 * i] = face[point].x()
            lips[2 * i + 1] = face[point].y()
        }
        outline[0] = face.minOf { it.x() }
        outline[1] = face.minOf { it.y() }
        outline[2] = face.maxOf { it.x() }
        outline[3] = face.maxOf { it.y() }
        return true
    }

    override fun close() = landmarker.close()

    companion object {
        private const val TAG = "LipTracker"
        private const val MODEL = "face_landmarker.task"

        /** Uses the GPU when asked to and able to, otherwise the CPU. */
        fun create(
            context: Context,
            preferGpu: Boolean,
            mode: RunningMode = RunningMode.VIDEO,
        ): LipTracker {
            if (preferGpu) {
                try {
                    return create(context, Delegate.GPU, mode)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "GPU tracking is unavailable, using the CPU", e)
                }
            }
            return create(context, Delegate.CPU, mode)
        }

        private fun create(context: Context, delegate: Delegate, mode: RunningMode): LipTracker {
            val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(modelOptions(context, MODEL, delegate))
                .setRunningMode(mode)
                .setNumFaces(1) // smoothing only works with a single face
                .build()
            val tracker = LipTracker(FaceLandmarker.createFromOptions(context, options), mode)
            try {
                // Run once now, so a broken GPU driver fails here where we can still fall back.
                tracker.track(CameraFrame(Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)))
            } catch (e: RuntimeException) {
                tracker.close()
                throw e
            }
            Log.i(TAG, "Tracking on $delegate")
            return tracker
        }
    }
}
