package app.lipstick.tryon.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import app.lipstick.tryon.camera.CameraFrame
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Finds the faces in live camera frames and follows them from one frame to the next. Call [find] from
 * one thread. The trackers have threads of their own, so the camera can already be seen while they load.
 *
 * MediaPipe follows one known face quickly, but looks for more in every frame if it may find more.
 * So one tracker follows a person who is alone, while another looks now and then whether someone has
 * joined them, and only then takes over. That one stays on the CPU, which is about as fast for several
 * faces, so its checks do not hold up the GPU.
 */
class LiveFaces(
    private val context: Context,
    private val preferGpu: Boolean,
    private val masker: FaceMasker,
) : AutoCloseable {
    private val soloWorker = Executors.newSingleThreadExecutor()
    private val groupWorker = Executors.newSingleThreadExecutor()
    private var solo: QuickStart<LipTracker>? = null
    private var group: QuickStart<LipTracker>? = null
    private var livePart: Bitmap? = null
    private var checkedPart: Bitmap? = null

    /** What a person who is alone is followed on, or null while it loads. [find] would wait for it. */
    val runsOn get() = solo?.runsOn

    /** What was learnt about the people in view. Start a new one when switching cameras. */
    class Scene {
        internal val search = LiveSearch()
        internal val people = People()
        internal val company = Company()
        internal var check: Future<List<Face>>? = null
        internal var checkedAtNs = 0L
    }

    /** Gets ready to follow everybody, up to [MOST_FACES], or only one person. Returns at once. */
    @Synchronized
    fun load(everyFace: Boolean) {
        if (solo == null) solo = tracker("LipTracker", soloWorker, preferGpu, maxFaces = 1)
        if (everyFace && group == null) {
            group = tracker("GroupTracker", groupWorker, preferGpu = false, MOST_FACES)
        } else if (!everyFace) {
            group?.close()
            group = null
        }
    }

    private fun tracker(name: String, worker: ExecutorService, preferGpu: Boolean, maxFaces: Int) =
        QuickStart(name, worker, preferGpu) { LipTracker.create(context, it, maxFaces = maxFaces) }.also { it.start() }

    /** [atNs] is when the camera took [frame]. */
    fun find(frame: CameraFrame, scene: Scene, spareHands: Boolean, atNs: Long): List<Face> {
        val width = frame.bitmap.width
        val height = frame.bitmap.height
        val area = scene.search.area(width, height)
        val searched = if (area.isAllOf(width, height)) frame.bitmap else copyOf(area, frame.bitmap, livePart)
        if (searched !== frame.bitmap) livePart = searched
        val group = synchronized(this) { group }
        val inGroup = group?.runsOn != null && scene.company.isGroup
        val found = if (inGroup) findGroup(group!!, searched, frame, scene) else find(solo!!, soloWorker, searched, frame).get()
        val faces = area.keep(found, width, height)
        scene.search.report(faces, width, height)
        if (group?.runsOn != null && !inGroup) lookForCompany(group, area, frame, faces, scene)

        val people = scene.people.follow(faces, width, height)
        // MediaPipe steadies a single face itself.
        val steady = if (!inGroup) faces else faces.mapIndexed { i, face -> people[i].steady(face, width, height, atNs) }
        if (spareHands) masker.check(frame, steady, people)
        return steady.mapIndexed { i, face ->
            face.with(
                if (spareHands) masker.latest(frame, face, people[i]) else null,
                people[i].light.update(face.lips, width, height, frame.bitmap::getPixel),
            )
        }
    }

    private fun find(tracker: QuickStart<LipTracker>, worker: ExecutorService, bitmap: Bitmap, frame: CameraFrame): Future<List<Face>> {
        val rotationDegrees = frame.rotationDegrees // the frame may be in use again by the time this runs
        return worker.submit(
            Callable { tracker.model?.find(bitmap, rotationDegrees, SystemClock.uptimeMillis()).orEmpty() },
        )
    }

    /** Follows several people, and hands over once there has been at most one for a while. */
    private fun findGroup(group: QuickStart<LipTracker>, searched: Bitmap, frame: CameraFrame, scene: Scene): List<Face> {
        val faces = find(group, groupWorker, searched, frame).get()
        if (!scene.company.staysAfter(faces.size)) {
            // The other tracker may first look where the person was long ago, so make sure it sees them.
            if (find(solo!!, soloWorker, searched, frame).get().size == faces.size) scene.company.leave()
        }
        return faces
    }

    /** Checks in the background, now and then, whether the person in [faces] is still alone. */
    private fun lookForCompany(group: QuickStart<LipTracker>, area: Area, frame: CameraFrame, faces: List<Face>, scene: Scene) {
        scene.check?.let {
            if (!it.isDone) return
            scene.check = null
            if (it.get().size > 1) scene.company.join()
        }
        val now = System.nanoTime()
        if (faces.isEmpty() || now - scene.checkedAtNs < CHECK_INTERVAL_NS) return
        scene.checkedAtNs = now
        // Copied here, because the frame is reused as soon as this returns.
        checkedPart = copyOf(area, frame.bitmap, checkedPart)
        scene.check = find(group, groupWorker, checkedPart!!, frame)
    }

    /** Copies [area] of [picture], into [reused] if that has the right size. */
    private fun copyOf(area: Area, picture: Bitmap, reused: Bitmap?): Bitmap {
        val copy = reused?.takeIf { it.width == area.width && it.height == area.height }
            ?: Bitmap.createBitmap(area.width, area.height, Bitmap.Config.ARGB_8888)
        Canvas(copy).drawBitmap(picture, -area.left.toFloat(), -area.top.toFloat(), null)
        return copy
    }

    /** Call it after the last [find] has returned. */
    override fun close() {
        solo?.close()
        group?.close()
        soloWorker.shutdown()
        groupWorker.shutdown()
    }

    companion object {
        /** Each face takes extra time in every frame. */
        const val MOST_FACES = 5

        private const val CHECK_INTERVAL_NS = 400_000_000L
    }
}
