package app.lipstick.tryon

import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore.Images.Media
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lipstick.tryon.camera.CameraFrame
import app.lipstick.tryon.face.Face
import app.lipstick.tryon.face.FaceMasker
import app.lipstick.tryon.face.LipContours
import app.lipstick.tryon.face.LipLight
import app.lipstick.tryon.face.LipTracker
import app.lipstick.tryon.face.LiveFaces
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.SHADES
import app.lipstick.tryon.photo.PhotoSaver
import app.lipstick.tryon.photo.PictureFaces
import app.lipstick.tryon.photo.PictureLoader
import app.lipstick.tryon.render.OffscreenRenderer
import com.google.mediapipe.tasks.core.Delegate
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real tracker and shader on the phone. Pictures are saved in the app's files folder for a
 * person to look at. See app/src/androidTest/README.md for where the photo comes from.
 */
@RunWith(AndroidJUnit4::class)
class LipstickOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val portrait by lazy { load("portrait.jpg") }

    private fun load(name: String): Bitmap =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .use(BitmapFactory::decodeStream).copy(Bitmap.Config.ARGB_8888, false)

    private fun frame(bitmap: Bitmap, rotationDegrees: Int = 0) = CameraFrame(bitmap).also {
        it.rotationDegrees = rotationDegrees
    }

    private val CameraFrame.face get() = faces.single()
    private val CameraFrame.lips get() = face.lips

    private fun CameraFrame.findLips() = apply {
        faces = LipTracker.create(context, Delegate.GPU).use { it.find(bitmap, rotationDegrees) }
        assertEquals("faces found", 1, faces.size)
        measureLight()
    }

    private fun CameraFrame.measureLight() {
        faces = faces.map {
            it.with(it.mask, LipLight().update(it.lips, bitmap.width, bitmap.height, bitmap::getPixel))
        }
    }

    /** The GPU takes a few seconds to load. Until then the CPU does the work. */
    private fun waitFor(delegate: Delegate, runsOn: () -> Delegate?) {
        val end = SystemClock.uptimeMillis() + 15_000
        while (runsOn() != delegate) {
            assertTrue("$delegate did not start", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(20)
        }
    }

    private val portraitFace by lazy { frame(portrait).findLips().face }

    /** The person's head, [faceWidth] pixels wide, with the face's middle at each of [places]. */
    private fun group(width: Int, height: Int, faceWidth: Float, places: List<Pair<Int, Int>>): Bitmap {
        val face = portraitFace
        val size = face.width(portrait.width, portrait.height)
        val scale = faceWidth / size
        val x = face.centerX * portrait.width
        val y = face.centerY * portrait.height
        val head = Rect(
            maxOf(0f, x - 0.75f * size).toInt(), maxOf(0f, y - size).toInt(),
            minOf(portrait.width.toFloat(), x + 0.75f * size).toInt(), minOf(portrait.height.toFloat(), y + size).toInt(),
        )
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(portrait.getPixel(5, 5))
        for ((atX, atY) in places) {
            canvas.drawBitmap(
                portrait, head,
                RectF(
                    atX + (head.left - x) * scale, atY + (head.top - y) * scale,
                    atX + (head.right - x) * scale, atY + (head.bottom - y) * scale,
                ),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
        }
        return picture
    }

    /** Checks that there is one face at each of [places] and no other. */
    private fun assertFaces(places: List<Pair<Int, Int>>, faces: List<Face>, width: Int, height: Int) {
        assertEquals("faces found", places.size, faces.size)
        for ((x, y) in places) {
            assertTrue("nobody at $x, $y", faces.any {
                hypot(it.centerX * width - x, it.centerY * height - y) < it.width(width, height) / 3
            })
        }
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
            assertTrue("picture differs at $rotation", difference(expected.getPixel(300, 550), drawn.getPixel(300, 550)) < 12)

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
        val lips = FloatArray(2 * LipContours.ALL.size)
        for (i in 0 until LipContours.SIZE) {
            val angle = PI + 2 * PI * i / LipContours.SIZE
            // The inner edge is deliberately 4 px too small, so it overlaps the teeth a little.
            for ((at, r) in listOf(i to (120f to 60f), LipContours.SIZE + i to (91f to 24f))) {
                lips[2 * at] = (200 + r.first * cos(angle)).toFloat() / 400
                lips[2 * at + 1] = (150 - r.second * sin(angle)).toFloat() / 300
            }
        }
        frame.faces = listOf(Face(lips, floatArrayOf(0f, 0f, 1f, 1f)))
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
        FaceMasker(context, preferGpu).use { masker ->
            waitFor(if (preferGpu) Delegate.GPU else Delegate.CPU, masker::runsOn)
            faces = faces.map { it.with(masker.maskOf(this, it).get(), it.lipLight) }
        }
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
        val behindHand = covered { drawBitmap(hand, 250f, 105f, null) }
        val halfBehindHand = covered { drawBitmap(hand, 345f, 120f, null) }
        val behindCup = covered {
            drawRoundRect(320f, 315f, 490f, 485f, 18f, 18f, Paint().apply { color = Color.rgb(70, 110, 170) })
            drawOval(320f, 295f, 490f, 335f, Paint().apply { color = Color.rgb(95, 135, 195) })
        }
        // The lips are where they are in the clear photo, so only the mask can make a difference.
        val clear = frame(portrait).findLips()
        fun hide(bitmap: Bitmap, preferGpu: Boolean) =
            CameraFrame(bitmap).also { it.faces = clear.faces }.findCovers(preferGpu)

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
            val seen = frame.face.mask!!.visibleLips(frame.lips)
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
                LiveFaces(context, preferGpu = true, masker).use { faces ->
                    faces.load(everyFace = true)
                    val scene = LiveFaces.Scene()
                    while (System.nanoTime() < end) {
                        faces.find(frame(small, 90), scene, spareHands = true, System.nanoTime())
                        frames++
                    }
                }
            }
            while (System.nanoTime() < end) {
                PictureFaces(context, masker).use {
                    val frame = frame(large, 90)
                    frame.faces = it.find(frame)
                    assertEquals("faces found in the photo", 1, frame.faces.size)
                    OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f))
                    photos++
                }
            }
            live.join()
        }
        Log.i("LipstickTest", "$frames frames and $photos photos in $seconds s")
        assertTrue("only $frames frames and $photos photos", frames > 10 * seconds && photos >= 2)
    }

    /** Faces this small are not found by searching the whole picture once. */
    @Test
    fun paintsEverybodyInAGroupPicture() {
        val places = listOf(
            400 to 500, 1000 to 640, 1600 to 480, 2250 to 610, 2900 to 520, 700 to 1500, 1450 to 1650, 2500 to 1580,
        )
        val frame = frame(group(3264, 2448, 140f, places))
        val start = System.nanoTime()
        FaceMasker(context, preferGpu = true).use { masker ->
            PictureFaces(context, masker).use { frame.faces = it.find(frame) }
        }
        Log.i("LipstickTest", "group picture searched in ${(System.nanoTime() - start) / 1_000_000} ms")
        assertFaces(places, frame.faces, 3264, 2448)
        for ((atX, atY) in places) {
            val face = frame.faces.minBy { hypot(it.centerX * 3264 - atX, it.centerY * 2448 - atY) }
            val scale = 140f / portraitFace.width(portrait.width, portrait.height)
            fun mouthWidth(lips: FloatArray, width: Int) = abs(lips[LipContours.SIZE] - lips[0]) * width
            val off = LipContours.ALL.indices.maxOf { i ->
                hypot(
                    face.lips[2 * i] * 3264 - atX - (portraitFace.lips[2 * i] - portraitFace.centerX) * portrait.width * scale,
                    face.lips[2 * i + 1] * 2448 - atY - (portraitFace.lips[2 * i + 1] - portraitFace.centerY) * portrait.height * scale,
                )
            } / (mouthWidth(portraitFace.lips, portrait.width) * scale)
            assertTrue("the lips at $atX, $atY are out by ${(100 * off).toInt()}% of the mouth", off < 0.08f)
        }

        val bare = OffscreenRenderer.render(frame, null)
        val painted = OffscreenRenderer.render(frame, Look(SHADES[0].rgb, 1f))
        save(Bitmap.createScaledBitmap(painted, 1632, 1224, true), "group")
        for (face in frame.faces) {
            val i = LipContours.SIZE / 4 // the middle of the lower lip
            val x = ((face.lips[2 * i] + face.lips[2 * (LipContours.SIZE + i)]) / 2 * 3264).toInt()
            val y = ((face.lips[2 * i + 1] + face.lips[2 * (LipContours.SIZE + i) + 1]) / 2 * 2448).toInt()
            assertTrue("lips at $x, $y are bare", difference(bare.getPixel(x, y), painted.getPixel(x, y)) > 15)
        }
    }

    /** Camera frames arrive sideways. This turns an upright picture into one. */
    private fun sideways(upright: Bitmap) =
        Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, Matrix().apply { postRotate(90f) }, false)

    /** People join and leave, and nobody else loses their lipstick over it. */
    @Test
    fun followsEverybodyInTheLiveView() {
        val spots = listOf(150 to 200, 520 to 330, 160 to 620, 540 to 760, 280 to 1090)
        FaceMasker(context, preferGpu = true).use { masker ->
            LiveFaces(context, preferGpu = true, masker).use { live ->
                live.load(everyFace = true)
                waitFor(Delegate.GPU, live::runsOn)
                waitFor(Delegate.GPU, masker::runsOn)
                val scene = LiveFaces.Scene()
                for (count in listOf(1, 2, 3, 4, 5, 1, 0, 2)) {
                    val places = spots.take(count)
                    val frame = frame(sideways(group(720, 1280, 180f, places)), 270)
                    val times = mutableListOf<Long>()
                    for (i in 0 until 90) {
                        val start = System.nanoTime()
                        frame.faces = live.find(frame, scene, spareHands = true, start)
                        times += System.nanoTime() - start
                        assertTrue("lost someone of $count in frame $i", frame.faces.size >= minOf(count, 1) || i < 3)
                        if (i >= 30) assertEquals("faces in frame $i", count, frame.faces.size)
                        // The pace of the camera, so checking for hands gets the time it has in use.
                        SystemClock.sleep(maxOf(0, 33 - times.last() / 1_000_000))
                    }
                    val steady = times.drop(30).sorted()
                    Log.i(
                        "LipstickTest",
                        "$count faces: median ${steady[30] / 100_000 / 10f} ms, 95% within ${steady[56] / 100_000 / 10f} ms",
                    )
                    assertFaces(places.map { (x, y) -> 1280 - y to x }, frame.faces, 1280, 720)
                    for (face in frame.faces) {
                        val seen = face.mask!!.visibleLips(face.lips)
                        assertTrue("only $seen of the lips seen with $count faces", seen >= 0.9f)
                    }
                }
            }
        }
    }

    /** About 3 m away with the back camera. The whole frame alone shows faces only up to about 1.5 m. */
    @Test
    fun findsSomeoneFurtherAway() {
        val frame = frame(sideways(group(720, 1280, 92f, listOf(300 to 420))), 270)
        FaceMasker(context, preferGpu = false).use { masker ->
            LiveFaces(context, preferGpu = false, masker).use { live ->
                live.load(everyFace = true)
                waitFor(Delegate.CPU, live::runsOn)
                val scene = LiveFaces.Scene()
                val found = (0 until 30).map { live.find(frame, scene, spareHands = false, System.nanoTime()).size }
                val first = found.indexOf(1)
                assertTrue("found after $first frames", first in 0..7)
                assertTrue("lost again: $found", found.drop(first).all { it == 1 })
            }
        }
    }

    private fun picture(name: String, bitmap: Bitmap, format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG): File =
        File(context.cacheDir, name).also { file -> file.outputStream().use { bitmap.compress(format, 95, it) } }

    @Test
    fun opensPicturesUprightAndSolid() {
        val files = mutableListOf<File>()
        try {
            // Blue on the left, red on the right, and a note that the phone was held sideways.
            val wide = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
            Canvas(wide).apply {
                drawColor(Color.RED)
                drawRect(0f, 0f, 200f, 200f, Paint().apply { color = Color.BLUE })
            }
            val turned = picture("turned.jpg", wide).also(files::add)
            ExifInterface(turned).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val upright = PictureLoader.load(context, Uri.fromFile(turned))
            assertEquals("200 x 400", "${upright.width} x ${upright.height}")
            assertTrue("top must be blue", Color.blue(upright.getPixel(100, 50)) > 200)
            assertTrue("bottom must be red", Color.red(upright.getPixel(100, 350)) > 200)

            val clear = picture("clear.png", Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888), Bitmap.CompressFormat.PNG)
            files += clear
            assertEquals(Color.WHITE, PictureLoader.load(context, Uri.fromFile(clear)).getPixel(25, 25))

            for ((width, height) in listOf(5200 to 3900, 9000 to 600)) {
                val big = picture("big.jpg", Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)).also(files::add)
                val opened = PictureLoader.load(context, Uri.fromFile(big))
                assertTrue("${opened.width} x ${opened.height}", opened.width * opened.height <= 3840 * 2160 && opened.width <= 4096)
                assertEquals(width.toFloat() / height, opened.width.toFloat() / opened.height, 0.05f)
            }

            val broken = File(context.cacheDir, "broken.jpg").also(files::add)
            broken.writeText("not a picture")
            assertThrows(IOException::class.java) { PictureLoader.load(context, Uri.fromFile(broken)) }
        } finally {
            files.forEach(File::delete)
        }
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
