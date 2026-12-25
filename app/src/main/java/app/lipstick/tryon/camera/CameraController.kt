package app.lipstick.tryon.camera

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.SessionConfig
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.LifecycleOwner
import app.lipstick.tryon.face.FaceMasker
import app.lipstick.tryon.face.LipLight
import app.lipstick.tryon.face.LipTracker
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.perf.FrameStats
import app.lipstick.tryon.render.OffscreenRenderer
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resumeWithException

/** What to run. The defaults can be overridden when launching the app, to compare speeds. */
data class PipelineConfig(
    val size: Size = Size(1280, 720),
    val preferGpu: Boolean = true,
    /** Hold 30 frames a second instead of letting the phone slow down in dim light. */
    val steadyFps: Boolean = true,
    /** Draw the tracked lip edges, to check how well they fit. */
    val showOutline: Boolean = false,
)

/** A finished picture, and whether there was a face to paint in it. */
class Photo(val picture: Bitmap, val hasFace: Boolean)

/** Runs the front camera, tracks lips in each frame before publishing it, and takes photos. */
class CameraController(
    private val context: Context,
    private val frames: FrameExchange,
    private val stats: FrameStats,
    private val config: PipelineConfig,
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var session: SessionConfig? = null
    private var capture: ImageCapture? = null
    private val masker = FaceMasker(context, config.preferGpu, stats::recordMask)

    // Photos get a thread and tracker of their own, so the live view keeps moving.
    private val photoWorker = Executors.newSingleThreadExecutor()
    private var photoTracker: LipTracker? = null

    // Used only on the worker thread.
    private var tracker: LipTracker? = null
    private var packedRows: ByteBuffer? = null
    private val lipLight = LipLight()

    suspend fun start(owner: LifecycleOwner) {
        val resolution = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                if (config.size.width * 3 == config.size.height * 4) {
                    AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                } else {
                    AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                },
            )
            .setResolutionStrategy(
                ResolutionStrategy(
                    config.size,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                ),
            )
            .build()
        val useCase = ImageAnalysis.Builder()
            .setResolutionSelector(resolution)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        useCase.setAnalyzer(worker) { image -> image.use(::process) }

        val cameras = ProcessCameraProvider.awaitInstance(context)
        val photos = ImageCapture.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(PHOTO_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                    )
                    .build(),
            )
            .build()
        val selector = CameraSelector.DEFAULT_FRONT_CAMERA
        val config = sessionFor(useCase, photos, cameras.getCameraInfo(selector))
        cameras.bindToLifecycle(owner, selector, config)
        provider = cameras
        analysis = useCase
        session = config
        capture = photos
    }

    /**
     * Holds the camera at 30 frames a second where the phone allows it. Left alone, phones lengthen
     * the exposure indoors, which looks brighter but drops to 20 frames a second and blurs movement.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun sessionFor(useCase: ImageAnalysis, photos: ImageCapture, camera: CameraInfo): SessionConfig {
        val session = SessionConfig.Builder(useCase, photos)
        if (config.steadyFps && STEADY_FPS in camera.supportedFrameRateRanges) {
            session.setFrameRateRange(STEADY_FPS)
        }
        session.setInterop(
            Camera2Interop.forSessionConfig { it.repeatingCaptureCallback = captureTimings },
        )
        return session.build()
    }

    private val captureTimings = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            val at = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            stats.recordCapture(at, result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0)
        }
    }

    private fun process(image: ImageProxy) {
        val tracker = tracker
            ?: LipTracker.create(context, config.preferGpu).also { tracker = it }
        val frame = frames.obtain(image.width, image.height)

        val start = System.nanoTime()
        copyPixels(image, frame)
        val copied = System.nanoTime()
        frame.rotationDegrees = image.imageInfo.rotationDegrees
        frame.mirror = true // people expect a front camera to behave like a mirror
        tracker.track(frame, SystemClock.uptimeMillis())
        if (frame.hasLips) {
            frame.lipLight = lipLight.update(frame.lips, image.width, image.height, frame.bitmap::getPixel)
            masker.update(frame)
        } else {
            lipLight.reset()
            masker.reset()
        }
        frame.copyNs = copied - start
        frame.trackNs = System.nanoTime() - copied
        frames.publish(frame)
    }

    /** Takes a photo at full quality with [look] applied, upright and mirrored like the live view. */
    suspend fun takePhoto(look: Look?): Photo = suspendCancellableCoroutine { waiting ->
        val capture = capture
        if (capture == null) {
            waiting.resumeWithException(IllegalStateException("The camera is not running"))
            return@suspendCancellableCoroutine
        }
        capture.takePicture(
            photoWorker,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    waiting.resumeWith(runCatching { image.use { paint(it, look) } })
                }

                override fun onError(e: ImageCaptureException) = waiting.resumeWithException(e)
            },
        )
    }

    private fun paint(image: ImageProxy, look: Look?): Photo {
        val frame = CameraFrame(image.toBitmap())
        frame.rotationDegrees = image.imageInfo.rotationDegrees
        frame.mirror = true
        val tracker = photoTracker
            ?: LipTracker.create(context, preferGpu = false, RunningMode.IMAGE).also { photoTracker = it }
        tracker.track(frame)
        if (frame.hasLips) {
            val size = frame.bitmap
            frame.lipLight = LipLight().update(frame.lips, size.width, size.height, size::getPixel)
            frame.mask = masker.maskOf(frame).get()
        }
        return Photo(OffscreenRenderer.render(frame, look), frame.hasLips)
    }

    private fun copyPixels(image: ImageProxy, frame: CameraFrame) {
        val plane = image.planes[0]
        val source = plane.buffer
        source.rewind()
        val rowBytes = image.width * 4
        if (plane.rowStride == rowBytes) {
            frame.bitmap.copyPixelsFromBuffer(source)
            return
        }
        // Some cameras pad each row, and a bitmap cannot skip the padding.
        val size = rowBytes * image.height
        val packed = packedRows?.takeIf { it.capacity() == size }
            ?: ByteBuffer.allocateDirect(size).also { packedRows = it }
        packed.clear()
        for (row in 0 until image.height) {
            source.limit(row * plane.rowStride + rowBytes)
            source.position(row * plane.rowStride)
            packed.put(source)
        }
        packed.flip()
        frame.bitmap.copyPixelsFromBuffer(packed)
    }

    override fun close() {
        analysis?.clearAnalyzer()
        session?.let { provider?.unbind(it) }
        photoWorker.execute { photoTracker?.close() }
        photoWorker.shutdown()
        // The masker goes last, because a frame still being processed may need it.
        worker.execute {
            tracker?.close()
            masker.close()
        }
        worker.shutdown()
    }

    private companion object {
        val STEADY_FPS = Range(30, 30)

        /** About 8 megapixels. Larger photos need several hundred megabytes of memory to paint. */
        val PHOTO_SIZE = Size(3840, 2160)
    }
}
