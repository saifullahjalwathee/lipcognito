package app.lipstick.tryon.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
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
    preferGpu: Boolean,
    private val onTimed: (Long) -> Unit = {},
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean()
    private val liveInput = newInput()
    private var lastStartNs = 0L

    private val segmenter = QuickStart("FaceMasker", worker, preferGpu, ::load).also { it.start() }

    /** What the model runs on now, or null while it loads. */
    val runsOn get() = segmenter.runsOn

    /**
     * Starts checking whoever in [frame] has waited longest, unless still busy. Returns at once.
     * [people] are those behind [faces], in the same order.
     */
    fun check(frame: CameraFrame, faces: List<Face>, people: List<Person>) {
        val now = System.nanoTime()
        if (faces.isEmpty() || now - lastStartNs < INTERVAL_NS / minOf(faces.size, 2)) return
        if (!busy.compareAndSet(false, true)) return
        lastStartNs = now
        val next = people.indices.minBy { people[it].checkedAtNs }
        val person = people[next]
        person.checkedAtNs = now
        // Copied here, because the frame is reused as soon as this returns.
        cropTo(liveInput, frame.bitmap, frame.frameToCrop(faces[next]))
        worker.execute {
            try {
                val start = System.nanoTime()
                person.mask = run(liveInput)
                onTimed(System.nanoTime() - start)
            } finally {
                busy.set(false)
            }
        }
    }

    /**
     * The newest result for [person], placed over their [face] in [frame]. Until someone has been
     * checked they count as covered, so lipstick never flashes over a hand.
     */
    fun latest(frame: CameraFrame, face: Face, person: Person) =
        FaceMask(person.mask ?: FaceMask.COVERED, frame.frameToCrop(face))

    /** Works on a still picture. [frame] must not change until the result is ready. */
    fun maskOf(frame: CameraFrame, face: Face): Future<FaceMask> = worker.submit(
        Callable {
            val input = newInput()
            val frameToCrop = frame.frameToCrop(face)
            cropTo(input, frame.bitmap, frameToCrop)
            FaceMask(run(input), frameToCrop)
        },
    )

    private fun run(input: Bitmap): ByteArray {
        val model = checkNotNull(segmenter.model) { "The masking model did not load" }
        // Never close this image: closing it recycles the bitmap, which is reused.
        val result = model.segment(BitmapImageBuilder(input).build())
        val face = result.confidenceMasks().get()[FACE_SKIN]
        val values = FloatArray(FaceMask.SIZE * FaceMask.SIZE)
        ByteBufferExtractor.extract(face).order(ByteOrder.nativeOrder()).asFloatBuffer().get(values)
        return ByteArray(values.size) { (values[it] * 255).toInt().toByte() }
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
            // Run once now, so a broken GPU driver fails here and not in the live view.
            model.segment(BitmapImageBuilder(newInput()).build())
        } catch (e: RuntimeException) {
            model.close()
            throw e
        }
        return model
    }

    override fun close() {
        segmenter.close()
        worker.shutdown()
    }

    private companion object {
        const val MODEL = "face_parts.tflite"

        /** The model's classes: background, hair, body skin, face skin, clothes, other things. */
        const val FACE_SKIN = 3

        /** 15 checks a second for one face and at most 30 for several, which keeps the phone cool. */
        const val INTERVAL_NS = 66_000_000L

        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

        fun newInput(): Bitmap =
            Bitmap.createBitmap(FaceMask.SIZE, FaceMask.SIZE, Bitmap.Config.ARGB_8888)

        fun CameraFrame.frameToCrop(face: Face) =
            FaceCrop.frameToCrop(face.outline, bitmap.width, bitmap.height, rotationDegrees)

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
