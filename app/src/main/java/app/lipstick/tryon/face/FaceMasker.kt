package app.lipstick.tryon.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Log
import app.lipstick.tryon.camera.CameraFrame
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finds hands, cups and other things in front of the face, on a thread of its own.
 *
 * This is slower than finding the lips, so the live view carries on with the newest result and never
 * waits. The result is held against the face, not the frame, so it stays in place as the head moves.
 */
class FaceMasker(
    private val context: Context,
    private val preferGpu: Boolean,
    private val onTimed: (Long) -> Unit = {},
) : AutoCloseable {
    @Volatile private var latest: ByteArray? = null

    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean()
    private val liveInput = newInput()
    private var lastStartNs = 0L

    /** Bumped when the face is lost, so a result still being worked out is not used for the next one. */
    @Volatile private var round = 0

    // Used only on the worker thread.
    private var model: ImageSegmenter? = null

    init {
        // Loading takes a moment, so get it done before the first face appears.
        worker.execute { model = load() }
    }

    /**
     * Gives [frame] the newest mask, and starts on the next one unless still busy. Returns at once.
     * Until a new face has been checked it counts as covered, so lipstick never flashes over a hand.
     */
    fun update(frame: CameraFrame) {
        offer(frame)
        frame.mask = FaceMask(latest ?: FaceMask.COVERED, frame.frameToCrop())
    }

    private fun offer(frame: CameraFrame) {
        val now = System.nanoTime()
        if (now - lastStartNs < INTERVAL_NS || !busy.compareAndSet(false, true)) return
        lastStartNs = now
        // Copied here, because the frame is reused as soon as this returns.
        cropTo(liveInput, frame.bitmap, frame.frameToCrop())
        val startedIn = round
        worker.execute {
            try {
                val start = System.nanoTime()
                val mask = run(liveInput)
                onTimed(System.nanoTime() - start)
                if (startedIn == round) latest = mask
            } finally {
                busy.set(false)
            }
        }
    }

    /** Works on a still picture. [frame] must not change until the result is ready. */
    fun maskOf(frame: CameraFrame): Future<FaceMask> = worker.submit(
        Callable {
            val input = newInput()
            val frameToCrop = frame.frameToCrop()
            cropTo(input, frame.bitmap, frameToCrop)
            FaceMask(run(input), frameToCrop)
        },
    )

    /** Forgets the current result, for when the face is lost. */
    fun reset() {
        round++
        latest = null
    }

    private fun run(input: Bitmap): ByteArray {
        val model = checkNotNull(model) { "The masking model did not load" }
        // Never close this image: closing it recycles the bitmap, which is reused.
        val result = model.segment(BitmapImageBuilder(input).build())
        val face = result.confidenceMasks().get()[FACE_SKIN]
        val values = FloatArray(FaceMask.SIZE * FaceMask.SIZE)
        ByteBufferExtractor.extract(face).order(ByteOrder.nativeOrder()).asFloatBuffer().get(values)
        return ByteArray(values.size) { (values[it] * 255).toInt().toByte() }
    }

    private fun load(): ImageSegmenter {
        if (preferGpu) {
            try {
                return load(Delegate.GPU)
            } catch (e: RuntimeException) {
                Log.w(TAG, "GPU masking is unavailable, using the CPU", e)
            }
        }
        return load(Delegate.CPU)
    }

    private fun load(delegate: Delegate): ImageSegmenter {
        val options = ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(modelOptions(context, MODEL, delegate))
            .setRunningMode(RunningMode.IMAGE)
            .setOutputConfidenceMasks(true)
            .setOutputCategoryMask(false)
            .build()
        val model = ImageSegmenter.createFromOptions(context, options)
        try {
            // Run once now, so a broken GPU driver fails here where we can still fall back.
            model.segment(BitmapImageBuilder(newInput()).build())
        } catch (e: RuntimeException) {
            model.close()
            throw e
        }
        Log.i(TAG, "Masking on $delegate")
        return model
    }

    override fun close() {
        worker.execute { model?.close() }
        worker.shutdown()
    }

    private companion object {
        const val TAG = "FaceMasker"
        const val MODEL = "face_parts.tflite"

        /** The model's classes: background, hair, body skin, face skin, clothes, other things. */
        const val FACE_SKIN = 3

        /** At most 15 times a second, which keeps the phone cool and still feels immediate. */
        const val INTERVAL_NS = 66_000_000L

        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

        fun newInput(): Bitmap =
            Bitmap.createBitmap(FaceMask.SIZE, FaceMask.SIZE, Bitmap.Config.ARGB_8888)

        fun CameraFrame.frameToCrop() =
            FaceCrop.frameToCrop(face, bitmap.width, bitmap.height, rotationDegrees)

        fun cropTo(input: Bitmap, source: Bitmap, frameToCrop: FloatArray) {
            val m = frameToCrop
            val size = FaceMask.SIZE.toFloat()
            val toInput = Matrix()
            toInput.setValues(
                floatArrayOf(
                    m[0] * size / source.width, m[3] * size / source.height, m[6] * size,
                    m[1] * size / source.width, m[4] * size / source.height, m[7] * size,
                    0f, 0f, 1f,
                ),
            )
            input.eraseColor(0xFF000000.toInt())
            Canvas(input).drawBitmap(source, toInput, smooth)
        }
    }
}
