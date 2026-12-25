package app.lipstick.tryon

import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.provider.MediaStore.Images.Media
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lipstick.tryon.camera.CameraFrame
import app.lipstick.tryon.face.FaceMasker
import app.lipstick.tryon.face.LipContours
import app.lipstick.tryon.face.LipLight
import app.lipstick.tryon.face.LipTracker
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.SHADES
import app.lipstick.tryon.photo.PhotoSaver
import app.lipstick.tryon.render.OffscreenRenderer
import com.google.mediapipe.tasks.vision.core.RunningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Runs the real tracker and shader on the phone. Pictures are saved in the app's files folder for a
 * person to look at. The portrait is the sample photo from Google's Face Landmarker tutorial.
 */
@RunWith(AndroidJUnit4::class)
class LipstickOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val portrait by lazy { load("portrait.png") }

    private fun load(name: String): Bitmap =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .use(BitmapFactory::decodeStream).copy(Bitmap.Config.ARGB_8888, false)

    private fun frame(bitmap: Bitmap, rotationDegrees: Int = 0) = CameraFrame(bitmap).also {
        it.rotationDegrees = rotationDegrees
    }

    private fun CameraFrame.findLips() = apply {
        LipTracker.create(context, preferGpu = true).use {
            it.track(this)
        }
        assertTrue("no face found", hasLips)
        measureLight()
    }

    private fun CameraFrame.measureLight() {
        lipLight = LipLight().update(lips, bitmap.width, bitmap.height, bitmap::getPixel)
    }

    private fun save(bitmap: Bitmap, name: String) =
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }

    private fun difference(a: Int, b: Int) = maxOf(
        abs(Color.red(a) - Color.red(b)),
        abs(Color.green(a) - Color.green(b)),
        abs(Color.blue(a) - Color.blue(b)),
    )

    @Test
    fun paintsOnlyTheLips() {
        val frame = frame(portrait).findLips()
        val bare = OffscreenRenderer.render(frame, null)
        val painted = OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f))

        val xs = LipContours.OUTER.indices.map { frame.lips[2 * it] * portrait.width }
        val ys = LipContours.OUTER.indices.map { frame.lips[2 * it + 1] * portrait.height }
        val margin = (xs.max() - xs.min()) * 0.05f
        var outside = 0
        for (y in 0 until portrait.height) for (x in 0 until portrait.width) {
            val nearLips = x > xs.min() - margin && x < xs.max() + margin && y > ys.min() - margin && y < ys.max() + margin
            if (!nearLips && bare.getPixel(x, y) != painted.getPixel(x, y)) outside++
        }
        assertEquals("changed pixels away from the lips", 0, outside)

        val n = LipContours.SIZE
        val changed = (0 until n).count { i ->
            val x = (frame.lips[2 * i] + frame.lips[2 * (n + i)]) / 2 * portrait.width
            val y = (frame.lips[2 * i + 1] + frame.lips[2 * (n + i) + 1]) / 2 * portrait.height
            difference(bare.getPixel(x.toInt(), y.toInt()), painted.getPixel(x.toInt(), y.toInt())) > 15
        }
        assertTrue("only $changed of $n lip points changed colour", changed >= n - 2)
    }

    /** The camera hands over sideways frames, so tracking and drawing must agree on every rotation. */
    @Test
    fun findsTheSameLipsInEveryRotation() {
        val upright = frame(portrait).findLips()
        val mouthWidth = (upright.lips[LipContours.SIZE] - upright.lips[0]).let(::abs) * portrait.width
        val expected = OffscreenRenderer.render(upright, null)
        for (rotation in listOf(90, 180, 270)) {
            val turned = Bitmap.createBitmap(
                portrait, 0, 0, portrait.width, portrait.height,
                Matrix().apply { postRotate(-rotation.toFloat()) }, false,
            )
            val frame = frame(turned, rotation).findLips()
            val drawn = OffscreenRenderer.render(frame, null)
            assertEquals(portrait.width, drawn.width)
            assertEquals(portrait.height, drawn.height)
            assertTrue("picture differs at $rotation", difference(expected.getPixel(300, 700), drawn.getPixel(300, 700)) < 12)

            for (i in LipContours.ALL.indices) {
                val x = frame.lips[2 * i]
                val y = frame.lips[2 * i + 1]
                val (ux, uy) = when (rotation) {
                    90 -> 1 - y to x
                    180 -> 1 - x to 1 - y
                    else -> y to 1 - x
                }
                val off = hypot((ux - upright.lips[2 * i]) * portrait.width, (uy - upright.lips[2 * i + 1]) * portrait.height)
                assertTrue("point $i is $off px out at $rotation", off < 0.12f * mouthWidth)
            }
        }
    }

    /** A drawn open mouth: skin, lips, dark opening and a row of teeth. */
    @Test
    fun leavesTeethMouthAndSkinBare() {
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        fun oval(rx: Float, ry: Float, color: Int) {
            paint.color = color
            canvas.drawOval(200 - rx, 150 - ry, 200 + rx, 150 + ry, paint)
        }
        canvas.drawColor(Color.rgb(205, 160, 135))
        oval(120f, 60f, Color.rgb(180, 105, 105))
        oval(95f, 34f, Color.rgb(35, 15, 15))
        paint.color = Color.rgb(225, 215, 200)
        canvas.drawRect(140f, 125f, 260f, 145f, paint)

        val frame = frame(bitmap)
        frame.hasLips = true
        for (i in 0 until LipContours.SIZE) {
            val angle = PI + 2 * PI * i / LipContours.SIZE
            // The inner edge is deliberately 4 px too small, so it overlaps the teeth a little.
            for ((at, r) in listOf(i to (120f to 60f), LipContours.SIZE + i to (91f to 24f))) {
                frame.lips[2 * at] = (200 + r.first * cos(angle)).toFloat() / 400
                frame.lips[2 * at + 1] = (150 - r.second * sin(angle)).toFloat() / 300
            }
        }
        frame.measureLight()
        val painted = OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f))
        save(painted, "drawn_mouth")
        fun change(x: Int, y: Int) = difference(bitmap.getPixel(x, y), painted.getPixel(x, y))
        assertTrue("teeth in the opening", change(200, 140) <= 2)
        assertTrue("teeth under the lip edge: ${change(200, 126)}", change(200, 126) <= 12)
        assertTrue("inside the mouth", change(200, 160) <= 2)
        assertTrue("skin", change(200, 40) <= 2)
        assertTrue("upper lip", change(200, 103) > 30)
        assertTrue("lower lip", change(200, 197) > 30)
    }

    private fun CameraFrame.findCovers(preferGpu: Boolean) = apply {
        mask = FaceMasker(context, preferGpu).use { it.maskOf(this).get() }
    }

    /** The share of the lips that changes colour. */
    private fun paintedShare(frame: CameraFrame, name: String): Float {
        val bare = OffscreenRenderer.render(frame, null)
        val painted = OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f))
        save(painted, name)
        val n = LipContours.SIZE
        return (0 until n).count { i ->
            val x = ((frame.lips[2 * i] + frame.lips[2 * (n + i)]) / 2 * bare.width).toInt()
            val y = ((frame.lips[2 * i + 1] + frame.lips[2 * (n + i) + 1]) / 2 * bare.height).toInt()
            difference(bare.getPixel(x, y), painted.getPixel(x, y)) > 15
        } / n.toFloat()
    }

    private fun covered(draw: Canvas.() -> Unit): Bitmap =
        portrait.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).draw() }

    @Test
    fun leavesHandsAndCupsBare() {
        // The person's own hand from the same photo, moved up over all or half of the mouth.
        val hand = load("hand.png")
        val behindHand = covered { drawBitmap(hand, 420f, 325f, null) }
        val halfBehindHand = covered { drawBitmap(hand, 490f, 325f, null) }
        val behindCup = covered {
            drawRoundRect(430f, 350f, 590f, 520f, 18f, 18f, Paint().apply { color = Color.rgb(70, 110, 170) })
            drawOval(430f, 335f, 590f, 372f, Paint().apply { color = Color.rgb(95, 135, 195) })
        }
        // The lips are where they are in the clear photo, so only the mask can make a difference.
        val clear = frame(portrait).findLips()
        fun hide(bitmap: Bitmap, preferGpu: Boolean) = CameraFrame(bitmap).also {
            it.hasLips = true
            clear.lips.copyInto(it.lips)
            clear.face.copyInto(it.face)
            it.lipLight = clear.lipLight
        }.findCovers(preferGpu)

        for (gpu in listOf(true, false)) {
            val on = if (gpu) "gpu" else "cpu"
            val seen = paintedShare(hide(portrait, gpu), "clear_$on")
            assertTrue("uncovered lips are only $seen painted on $on", seen >= 0.9f)
            val onHand = paintedShare(hide(behindHand, gpu), "hand_$on")
            assertTrue("hand is $onHand painted on $on", onHand <= 0.05f)
            val half = paintedShare(hide(halfBehindHand, gpu), "half_$on")
            assertTrue("half-covered lips are $half painted on $on", half in 0.2f..0.7f)
            val onCup = paintedShare(hide(behindCup, gpu), "cup_$on")
            assertTrue("cup is $onCup painted on $on", onCup <= 0.05f)
        }
    }

    /** Camera photos arrive sideways, so the mask must be turned the same way as the lips. */
    @Test
    fun masksEveryRotation() {
        for (rotation in listOf(90, 180, 270)) {
            val turned = Bitmap.createBitmap(
                portrait, 0, 0, portrait.width, portrait.height,
                Matrix().apply { postRotate(-rotation.toFloat()) }, false,
            )
            val frame = frame(turned, rotation).findLips().findCovers(preferGpu = true)
            val seen = frame.mask!!.visibleLips(frame.lips)
            assertTrue("only $seen of the lips seen at $rotation", seen >= 0.9f)
        }
    }

    /** Photos are worked on while the live view keeps going, so the two must not disturb each other. */
    @Test
    fun takesPhotosWhileTheLiveViewRuns() {
        val seconds = InstrumentationRegistry.getArguments().getString("seconds")?.toInt() ?: 15
        val end = System.nanoTime() + seconds * 1_000_000_000L
        val sideways = Matrix().apply { postRotate(-90f) }
        val small = Bitmap.createBitmap(portrait, 0, 0, portrait.width, portrait.height, sideways, false)
        val large = Bitmap.createScaledBitmap(small, 3264, 3264 * small.height / small.width, true)
        var frames = 0
        var photos = 0
        FaceMasker(context, preferGpu = true).use { masker ->
            val live = thread {
                LipTracker.create(context, preferGpu = true).use { tracker ->
                    while (System.nanoTime() < end) {
                        val frame = frame(small, 90)
                        tracker.track(frame, frames * 33L)
                        if (frame.hasLips) masker.update(frame)
                        frames++
                    }
                }
            }
            while (System.nanoTime() < end) {
                LipTracker.create(context, preferGpu = false, RunningMode.IMAGE).use { tracker ->
                    val frame = frame(large, 90)
                    tracker.track(frame)
                    assertTrue("no face found in the photo", frame.hasLips)
                    frame.mask = masker.maskOf(frame).get()
                    OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f))
                    photos++
                }
            }
            live.join()
        }
        Log.i("LipstickTest", "$frames frames and $photos photos in $seconds s")
        assertTrue("only $frames frames and $photos photos", frames > 10 * seconds && photos > 3)
    }

    @Test
    fun savesPhotosToTheGallery() {
        val gallery = context.contentResolver
        fun photos() = gallery.query(Media.EXTERNAL_CONTENT_URI, arrayOf(Media._ID), null, null, null)!!
            .use { rows -> buildSet { while (rows.moveToNext()) add(rows.getLong(0)) } }
        val before = photos()
        PhotoSaver.save(context, portrait)
        val added = (photos() - before).single()
        val uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, added)
        try {
            val saved = gallery.openInputStream(uri)!!.use(BitmapFactory::decodeStream)
            assertEquals(portrait.width, saved.width)
            assertEquals(portrait.height, saved.height)
        } finally {
            gallery.delete(uri, null, null)
        }
    }

    @Test
    fun savesPicturesToLookAt() {
        val frame = frame(portrait).findLips()
        save(OffscreenRenderer.render(frame, null), "bare")
        for (shade in SHADES) save(OffscreenRenderer.render(frame, Look(shade.rgb, 0.7f)), shade.name.replace(' ', '_'))
        save(OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f)), "Classic_Red_full")
    }
}
