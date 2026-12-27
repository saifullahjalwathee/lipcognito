package app.lipstick.tryon.photo

import android.content.Context
import android.graphics.Bitmap
import app.lipstick.tryon.camera.CameraFrame
import app.lipstick.tryon.face.Area
import app.lipstick.tryon.face.Face
import app.lipstick.tryon.face.FaceMasker
import app.lipstick.tryon.face.LipLight
import app.lipstick.tryon.face.LipTracker
import app.lipstick.tryon.face.SearchAreas
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode

/** Finds everybody in a still picture, including small faces in a group. Use it on one thread. */
class PictureFaces(private val context: Context, private val masker: FaceMasker) : AutoCloseable {
    private var tracker: LipTracker? = null

    /** [frame] must not change until this returns. */
    fun find(frame: CameraFrame): List<Face> {
        val tracker = tracker
            ?: LipTracker.create(context, Delegate.CPU, RunningMode.IMAGE, MOST_FACES).also { tracker = it }
        val picture = frame.bitmap
        var faces = emptyList<Face>()
        for (area in SearchAreas.ofPicture(picture.width, picture.height)) {
            faces = area.keep(tracker.find(area, frame), picture.width, picture.height, faces)
        }
        // The lips of a face that was small in its part can be well out of place, so look again from close by.
        faces = faces.map { face ->
            val area = SearchAreas.around(face, picture.width, picture.height)
            area.keep(tracker.find(area, frame), picture.width, picture.height).find(face::isSameAs) ?: face
        }
        val masks = faces.map { masker.maskOf(frame, it) }
        return faces.mapIndexed { i, face ->
            val light = LipLight().update(face.lips, picture.width, picture.height, picture::getPixel)
            face.with(masks[i].get(), light)
        }
    }

    private fun LipTracker.find(area: Area, frame: CameraFrame): List<Face> {
        val picture = frame.bitmap
        if (area.isAllOf(picture.width, picture.height)) return find(picture, frame.rotationDegrees)
        val part = Bitmap.createBitmap(picture, area.left, area.top, area.width, area.height)
        return find(part, frame.rotationDegrees).also { part.recycle() }
    }

    override fun close() {
        tracker?.close()
    }

    private companion object {
        /** In each part of the picture, so a large group can have more. */
        const val MOST_FACES = 20
    }
}
