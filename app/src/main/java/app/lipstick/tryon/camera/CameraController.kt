package app.lipstick.tryon.camera

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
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
import app.lipstick.tryon.face.Face
import app.lipstick.tryon.face.FaceMasker
import app.lipstick.tryon.face.LiveFaces
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.Options
import app.lipstick.tryon.perf.FrameStats
import app.lipstick.tryon.photo.PictureFaces
import app.lipstick.tryon.render.OffscreenRenderer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resumeWithException

/** What to run. The defaults can be overridden when launching the app, to compare speeds. */
data class PipelineConfig(
    val size: Size = Size(1280, 720),
    /** Find faces on the GPU instead of the CPU. */
    val trackOnGpu: Boolean = true,
    /** Look for hands and cups on the GPU instead of the CPU. */
    val maskOnGpu: Boolean = true,
    /** Hold 30 frames a second instead of letting the phone slow down in dim light. */
    val steadyFps: Boolean = true,
    /** Draw the tracked lip edges, to check how well they fit. */
    val showOutline: Boolean = false,
)

/** A finished picture, and whether there was a face to paint in it. */
class Photo(val picture: Bitmap, val hasFace: Boolean)

/** Runs a camera, tracks lips in each frame before publishing it, and takes photos. */
class CameraController(
    private val context: Context,
    private val frames: FrameExchange,
    private val stats: FrameStats,
    private val config: PipelineConfig,
    options: Options = Options(),
) : AutoCloseable {
    /** Changes to who is painted and to the frame rate take effect at the next [start]. */
    @Volatile var options = options

    private var provider: ProcessCameraProvider? = null
    private var running: Running? = null
    private val masker = FaceMasker(context, config.maskOnGpu, stats::recordMask)

    private val worker = Executors.newSingleThreadExecutor()
    private var packedRows: ByteBuffer? = null // used only on the worker thread
    private val liveFaces = LiveFaces(context, config.trackOnGpu, masker)

    // Photos get a thread and tracker of their own, so the live view keeps moving.
    private val photoWorker = Executors.newSingleThreadExecutor()
    private val pictureFaces = PictureFaces(context, masker)

    /** One stretch of using one camera. */
    private class Running(
        val front: Boolean,
        val analysis: ImageAnalysis,
        val capture: ImageCapture,
        val session: SessionConfig,
    )

    init {
        // Loading takes a while, so begin before the camera is needed.
        liveFaces.load(options.everyFace)
    }

    /** Starts the front or back camera, instead of any that is running. Call it on the main thread. */
    suspend fun start(owner: LifecycleOwner, front: Boolean) {
        val cameras = provider ?: ProcessCameraProvider.awaitInstance(context).also { provider = it }
        stop()
        liveFaces.load(options.everyFace)
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                resolution(
                    config.size,
                    if (config.size.width * 3 == config.size.height * 4) {
                        AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                    } else {
                        AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                    },
                ),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        val capture = ImageCapture.Builder()
            .setResolutionSelector(resolution(PHOTO_SIZE, AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY))
            .build()
        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val session = sessionFor(analysis, capture, cameras.getCameraInfo(selector))
        val scene = LiveFaces.Scene()
        analysis.setAnalyzer(worker) { image -> image.use { process(it, front, scene) } }
        cameras.bindToLifecycle(owner, selector, session)
        running = Running(front, analysis, capture, session)
    }

    private fun resolution(size: Size, shape: AspectRatioStrategy) = ResolutionSelector.Builder()
        .setAspectRatioStrategy(shape)
        .setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
        .build()

    /** Turns the camera off. Call it on the main thread. */
    fun stop() {
        running?.let {
            it.analysis.clearAnalyzer()
            provider?.unbind(it.session)
        }
        running = null
    }

    /**
     * Holds the camera at 30 frames a second where the phone allows it. Left alone, phones lengthen
     * the exposure indoors, which looks brighter but drops to 20 frames a second and blurs movement.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun sessionFor(useCase: ImageAnalysis, photos: ImageCapture, camera: CameraInfo): SessionConfig {
        val session = SessionConfig.Builder(useCase, photos)
        if (config.steadyFps && !options.brighterInDim && STEADY_FPS in camera.supportedFrameRateRanges) {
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

    private fun process(image: ImageProxy, front: Boolean, scene: LiveFaces.Scene) {
        val frame = frames.obtain(image.width, image.height)
        val start = System.nanoTime()
        copyPixels(image, frame)
        val copied = System.nanoTime()
        frame.rotationDegrees = image.imageInfo.rotationDegrees
        frame.mirror = front // people expect a front camera to behave like a mirror
        // Until the tracker has loaded, show the camera as it is instead of a black screen.
        frame.faces = if (liveFaces.runsOn != null) {
            liveFaces.find(frame, scene, options.spareHands, image.imageInfo.timestamp)
        } else {
            emptyList()
        }
        frame.copyNs = copied - start
        frame.trackNs = System.nanoTime() - copied
        frames.publish(frame)
    }

    /** Takes a photo at full quality with [look] applied, upright, and the way round the options say. */
    suspend fun takePhoto(look: Look?): Photo = suspendCancellableCoroutine { waiting ->
        val running = running
        if (running == null) {
            waiting.resumeWithException(IllegalStateException("The camera is not running"))
            return@suspendCancellableCoroutine
        }
        running.capture.takePicture(
            photoWorker,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    waiting.resumeWith(runCatching { image.use { paint(it, running.front, look) } })
                }

                override fun onError(e: ImageCaptureException) = waiting.resumeWithException(e)
            },
        )
    }

    private fun paint(image: ImageProxy, front: Boolean, look: Look?): Photo {
        val frame = CameraFrame(image.toBitmap())
        frame.rotationDegrees = image.imageInfo.rotationDegrees
        frame.mirror = front && options.mirrorSelfies
        frame.faces = options.choose(pictureFaces.find(frame), frame.bitmap.width, frame.bitmap.height)
        return Photo(OffscreenRenderer.render(frame, look), frame.faces.isNotEmpty())
    }

    /** Finds everybody in a still [picture], which must not change until this returns. */
    suspend fun findFaces(picture: CameraFrame): List<Face> = suspendCancellableCoroutine { waiting ->
        photoWorker.execute { waiting.resumeWith(runCatching { pictureFaces.find(picture) }) }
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
        stop()
        photoWorker.execute(pictureFaces::close)
        photoWorker.shutdown()
        // A frame still being processed may need these two, so they go after it.
        worker.execute {
            liveFaces.close()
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
