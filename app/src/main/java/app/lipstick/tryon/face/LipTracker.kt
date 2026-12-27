package app.lipstick.tryon.face

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker

/** Finds faces and their lips in camera frames or single pictures. Use it on one thread at a time. */
class LipTracker private constructor(
    private val landmarker: FaceLandmarker,
    private val mode: RunningMode,
) : AutoCloseable {
    private var lastTimestampMs = 0L

    /**
     * [rotationDegrees] is the clockwise turn that makes [bitmap] upright. [timestampMs] only matters
     * for video, where each frame builds on the one before.
     */
    fun find(bitmap: Bitmap, rotationDegrees: Int, timestampMs: Long = 0): List<Face> {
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
        return result.faceLandmarks().map { points ->
            val lips = FloatArray(2 * LipContours.ALL.size)
            LipContours.ALL.forEachIndexed { i, point ->
                lips[2 * i] = points[point].x()
                lips[2 * i + 1] = points[point].y()
            }
            val outline = floatArrayOf(
                points.minOf { it.x() }, points.minOf { it.y() }, points.maxOf { it.x() }, points.maxOf { it.y() },
            )
            Face(lips, outline)
        }
    }

    override fun close() = landmarker.close()

    companion object {
        private const val MODEL = "face_landmarker.task"

        /**
         * Loads the model on [delegate], or throws if it does not work there. With a [maxFaces] of 1,
         * video is also steadied; with more it is not, see [Steadier].
         */
        fun create(
            context: Context,
            delegate: Delegate,
            mode: RunningMode = RunningMode.VIDEO,
            maxFaces: Int = 1,
        ): LipTracker {
            val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(modelOptions(context, MODEL, delegate))
                .setRunningMode(mode)
                .setNumFaces(maxFaces)
                .build()
            val tracker = LipTracker(FaceLandmarker.createFromOptions(context, options), mode)
            try {
                // Run once now, so a broken GPU driver fails here and not in the live view.
                tracker.find(Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888), 0)
            } catch (e: RuntimeException) {
                tracker.close()
                throw e
            }
            return tracker
        }
    }
}
