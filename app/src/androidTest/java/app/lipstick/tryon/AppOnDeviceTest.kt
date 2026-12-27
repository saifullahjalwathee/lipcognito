package app.lipstick.tryon

import android.Manifest.permission.CAMERA
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore.Images.Media
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lipstick.tryon.camera.CameraController
import app.lipstick.tryon.camera.FrameExchange
import app.lipstick.tryon.camera.PipelineConfig
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.Options
import app.lipstick.tryon.model.SHADES
import app.lipstick.tryon.perf.FrameStats
import app.lipstick.tryon.ui.CUSTOM_SHADE
import app.lipstick.tryon.ui.PickedColor
import app.lipstick.tryon.ui.SettingsSheet
import app.lipstick.tryon.ui.ShadePicker
import app.lipstick.tryon.ui.Studio
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Checks the camera and the controls. Nothing the camera sees is saved. */
@RunWith(AndroidJUnit4::class)
class AppOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Some phones do not let a test grant this itself. */
    @Before
    fun cameraIsAllowed() = assertTrue(
        "Open the app and allow the camera first",
        context.checkSelfPermission(CAMERA) == PackageManager.PERMISSION_GRANTED,
    )

    private fun open() = instrumentation.startActivitySync(
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as MainActivity

    @Test
    fun takesUprightPhotosWithBothCameras() = runBlocking {
        // The app must be on screen to use the camera. Its own live view is swapped for an empty one.
        val activity = open()
        instrumentation.runOnMainSync { activity.setContent {} }
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val camera = CameraController(context, FrameExchange(), FrameStats(), PipelineConfig())
        try {
            // Switched twice, as the button on screen does.
            for (front in listOf(true, false, true)) {
                val photo = withTimeout(20_000) {
                    withContext(Dispatchers.Main) {
                        owner.lifecycle.currentState = Lifecycle.State.RESUMED
                        camera.start(owner, front)
                        camera.takePhoto(Look(SHADES[0].rgb, 1f))
                    }
                }
                val size = "${photo.picture.width} x ${photo.picture.height}"
                assertTrue("a photo held upright must be tall, not $size", photo.picture.height > photo.picture.width)
                assertTrue("only $size", photo.picture.width >= 1080)
            }
        } finally {
            instrumentation.runOnMainSync {
                camera.close()
                owner.lifecycle.currentState = Lifecycle.State.DESTROYED
                activity.finish()
            }
        }
    }

    /** The real screen with a sample picture in it. The camera stays off, and the saved copy is deleted. */
    @Test
    fun paintsAndSavesAPickedPicture() {
        val file = File(context.cacheDir, "picked.jpg")
        instrumentation.context.assets.open("portrait.jpg").use { from -> file.outputStream().use(from::copyTo) }
        val original = BitmapFactory.decodeFile(file.path)
        val gallery = context.contentResolver
        fun photos() = gallery.query(Media.EXTERNAL_CONTENT_URI, arrayOf(Media._ID), null, null, null)!!
            .use { rows -> buildSet { while (rows.moveToNext()) add(rows.getLong(0)) } }
        val before = photos()
        var closed = false
        val activity = open()
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    MaterialTheme(darkColorScheme()) {
                        Studio(PipelineConfig(), false, cameraAllowed = false, Uri.fromFile(file), {}) { closed = true }
                    }
                }
            }
            val takePhoto = context.getString(R.string.take_photo)
            val shown = SystemClock.uptimeMillis()
            waitUntil("the picture is on screen") { node(context.getString(R.string.close_picture)) != null }
            // Only the button around the label knows whether it can be used.
            waitUntil("the picture has been searched") { node(takePhoto)?.parent?.also { it.refresh() }?.isEnabled == true }
            Log.i("LipstickTest", "picture ready after ${SystemClock.uptimeMillis() - shown} ms, right after opening the app")
            SystemClock.sleep(500) // until it is drawn
            save(instrumentation.uiAutomation.takeScreenshot(), "picture_painted")
            tap(context.getString(R.string.custom_color))
            SystemClock.sleep(500) // until the picker is open
            save(instrumentation.uiAutomation.takeScreenshot(), "picture_picker")
            tap(SHADES[0].name)
            tap(takePhoto)
            waitUntil("a copy is saved") { photos() != before }
            SystemClock.sleep(500) // until it is written completely
            val saved = gallery.openInputStream(ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, (photos() - before).single()))!!
                .use(BitmapFactory::decodeStream)
            assertEquals(original.width, saved.width)
            assertEquals(original.height, saved.height)
            val painted = (0 until saved.height step 4).sumOf { y ->
                (0 until saved.width step 4).count { x ->
                    abs(android.graphics.Color.green(saved.getPixel(x, y)) - android.graphics.Color.green(original.getPixel(x, y))) > 40
                }
            }
            val share = painted * 16f / (saved.width * saved.height)
            assertTrue("${share * 100}% of the picture was painted", share in 0.001f..0.02f)

            tap(context.getString(R.string.no_lipstick))
            save(instrumentation.uiAutomation.takeScreenshot(), "picture_bare")
            tap(context.getString(R.string.close_picture))
            assertTrue("the close button does nothing", closed)
        } finally {
            instrumentation.runOnMainSync(activity::finish)
            for (id in photos() - before) gallery.delete(ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id), null, null)
            file.delete()
        }
    }

    @Test
    fun pickerFollowsTheFinger() {
        var custom by mutableStateOf(PickedColor(340f, 0.5f, 0.5f))
        var selected by mutableIntStateOf(CUSTOM_SHADE)
        val activity = open()
        instrumentation.runOnMainSync {
            activity.setContent {
                Box(Modifier.fillMaxSize().background(Color.DarkGray)) {
                    ShadePicker(
                        selected, { selected = it }, custom, { custom = it }, 0.7f, {}, false, {},
                        Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        SystemClock.sleep(1500)
        save(instrumentation.uiAutomation.takeScreenshot(), "picker")
        try {
            val tone = find(context.getString(R.string.tone))
            // From the middle to a quarter in from the left, a quarter down from the top.
            drag(tone.exactCenterX(), tone.exactCenterY(), tone.left + tone.width() * 0.25f, tone.top + tone.height() * 0.25f)
            assertEquals(0.25f, custom.saturation, 0.03f)
            assertEquals(0.75f, custom.brightness, 0.03f)
            assertEquals("tone must not change the hue", 340f, custom.hue, 0f)

            val hue = find(context.getString(R.string.hue))
            // Past the right end, where it must stop at the last colour.
            drag(hue.exactCenterX(), hue.exactCenterY(), hue.right + 30f, hue.exactCenterY())
            assertEquals(360f, custom.hue, 0f)
            assertEquals("hue must not change the tone", 0.25f, custom.saturation, 0.03f)

            // Folded away the colour stays, and both the arrow and the rainbow circle bring it back.
            val picked = custom
            tap(context.getString(R.string.hide_picker))
            assertEquals("the picker is still in the way", null, node(context.getString(R.string.tone)))
            save(instrumentation.uiAutomation.takeScreenshot(), "picker_folded")
            tap(context.getString(R.string.show_picker))
            find(context.getString(R.string.tone))
            tap(context.getString(R.string.custom_color))
            assertEquals("the picker is still in the way", null, node(context.getString(R.string.tone)))
            tap(context.getString(R.string.custom_color))
            find(context.getString(R.string.tone))
            assertEquals(picked, custom)
            assertEquals(CUSTOM_SHADE, selected)

            tap(SHADES[1].name)
            assertEquals(1, selected)
        } finally {
            instrumentation.runOnMainSync(activity::finish)
        }
    }

    @Test
    fun settingsSwitchOnAndOff() {
        var options by mutableStateOf(Options())
        val activity = open()
        instrumentation.runOnMainSync {
            activity.setContent { MaterialTheme(darkColorScheme()) { SettingsSheet(options, { options = it }) {} } }
        }
        SystemClock.sleep(1500)
        save(instrumentation.uiAutomation.takeScreenshot(), "settings")
        try {
            fun tap(title: Int) = tap(context.getString(title))
            tap(R.string.every_face)
            assertEquals(Options(everyFace = false), options)
            tap(R.string.brighter)
            assertEquals(Options(everyFace = false, brighterInDim = true), options)
            tap(R.string.every_face)
            tap(R.string.spare_hands)
            tap(R.string.mirror_selfies)
            tap(R.string.keep_screen_on)
            assertEquals(Options(true, spareHands = false, mirrorSelfies = false, brighterInDim = true, keepScreenOn = false), options)

            tap(R.string.licences)
            // The start of the page and the end of the text, which is too far down to be on screen.
            waitUntil("the licences are on screen") { node("What Lipcognito is built on") != null }
            save(instrumentation.uiAutomation.takeScreenshot(), "licences")
            val licences = context.assets.open("licences.txt").bufferedReader().readText()
            for (part in listOf("MIT License", "Apache License", "# tasks-core-", "# litert-")) assertTrue("no $part", part in licences)
            tap(R.string.close_licences)
            find(context.getString(R.string.licences))
        } finally {
            instrumentation.runOnMainSync(activity::finish)
        }
    }

    @Test
    fun rememberedSettingsSurviveARestart() {
        val settings = emptySettings()
        assertEquals("a new install", Options(), Options.load(settings))
        val changed = Options(everyFace = false, spareHands = false, mirrorSelfies = false, brighterInDim = true, keepScreenOn = false)
        changed.save(settings)
        assertEquals(changed, Options.load(settings))
    }

    @Test
    fun rememberedColorsSurviveARestart() {
        val settings = emptySettings()
        val color = PickedColor(12f, 0f, 0.3f) // grey, so red, green and blue alone would lose the hue
        color.save(settings)
        assertEquals(color, PickedColor.load(settings))
        assertTrue(abs((color.rgb shr 16 and 0xFF) - 77) <= 1)
    }

    private fun emptySettings() = context.getSharedPreferences("test", 0).also { it.edit(commit = true) { clear() } }

    private fun waitUntil(what: String, done: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 20_000
        while (!done()) {
            assertTrue("waited too long until $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(50)
        }
    }

    private fun find(description: String): Rect {
        val node = checkNotNull(node(description)) { "\"$description\" is not on screen" }
        return Rect().also(node::getBoundsInScreen)
    }

    private fun node(description: String): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node?.refresh() != true) return null // Android remembers old states for a while
            if (node.contentDescription == description || node.text?.toString() == description) return node
            return (0 until node.childCount).firstNotNullOfOrNull { search(node.getChild(it)) }
        }
        return search(instrumentation.uiAutomation.rootInActiveWindow)
    }

    private fun tap(description: String) {
        val place = find(description)
        drag(place.exactCenterX(), place.exactCenterY(), place.exactCenterX(), place.exactCenterY())
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY)
        if (fromX != toX || fromY != toY) {
            for (i in 1..10) {
                send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 10, fromY + (toY - fromY) * i / 10)
                SystemClock.sleep(16)
            }
        }
        send(MotionEvent.ACTION_UP, toX, toY)
        SystemClock.sleep(300)
    }

    private fun save(bitmap: Bitmap, name: String) =
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
}
