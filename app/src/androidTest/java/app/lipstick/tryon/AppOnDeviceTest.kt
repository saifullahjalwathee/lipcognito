package app.lipstick.tryon

import android.Manifest.permission.CAMERA
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lipstick.tryon.camera.CameraController
import app.lipstick.tryon.camera.FrameExchange
import app.lipstick.tryon.camera.PipelineConfig
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.SHADES
import app.lipstick.tryon.perf.FrameStats
import app.lipstick.tryon.ui.CUSTOM_SHADE
import app.lipstick.tryon.ui.PickedColor
import app.lipstick.tryon.ui.ShadePicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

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
    fun takesUprightPhotosAtFullQuality() = runBlocking {
        // The app must be on screen to use the camera. Its own live view is swapped for an empty one.
        val activity = open()
        instrumentation.runOnMainSync { activity.setContent {} }
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val camera = CameraController(context, FrameExchange(), FrameStats(), PipelineConfig())
        try {
            val photo = withTimeout(20_000) {
                withContext(Dispatchers.Main) {
                    owner.lifecycle.currentState = Lifecycle.State.RESUMED
                    camera.start(owner)
                    camera.takePhoto(Look(SHADES[0].rgb, 1f))
                }
            }
            val size = "${photo.picture.width} x ${photo.picture.height}"
            assertTrue("a photo held upright must be tall, not $size", photo.picture.height > photo.picture.width)
            assertTrue("only $size", photo.picture.width >= 1080)
        } finally {
            instrumentation.runOnMainSync {
                camera.close()
                owner.lifecycle.currentState = Lifecycle.State.DESTROYED
                activity.finish()
            }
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

            val shade = find(SHADES[1].name)
            drag(shade.exactCenterX(), shade.exactCenterY(), shade.exactCenterX(), shade.exactCenterY())
            assertEquals(1, selected)
        } finally {
            instrumentation.runOnMainSync(activity::finish)
        }
    }

    @Test
    fun rememberedColorsSurviveARestart() {
        val settings = context.getSharedPreferences("test", 0)
        val color = PickedColor(12f, 0f, 0.3f) // grey, so red, green and blue alone would lose the hue
        color.save(settings)
        assertEquals(color, PickedColor.load(settings))
        assertTrue(abs((color.rgb shr 16 and 0xFF) - 77) <= 1)
        context.deleteSharedPreferences("test")
    }

    private fun find(description: String): Rect {
        val root = instrumentation.uiAutomation.rootInActiveWindow
        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null || node.contentDescription == description) return node
            return (0 until node.childCount).firstNotNullOfOrNull { search(node.getChild(it)) }
        }
        val node = checkNotNull(search(root)) { "\"$description\" is not on screen" }
        return Rect().also(node::getBoundsInScreen)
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
