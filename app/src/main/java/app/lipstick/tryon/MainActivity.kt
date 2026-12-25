package app.lipstick.tryon

import android.content.Intent
import android.os.Bundle
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import app.lipstick.tryon.camera.PipelineConfig
import app.lipstick.tryon.ui.TryOnScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val showStats = BuildConfig.DEBUG || intent.getBooleanExtra("stats", false)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                TryOnScreen(pipelineConfig(intent), showStats)
            }
        }
    }

    /** Speed tests: `adb shell am start -n <app>/.MainActivity --es delegate cpu --es size 640x480` */
    private fun pipelineConfig(intent: Intent): PipelineConfig {
        val defaults = PipelineConfig()
        val size = intent.getStringExtra("size")
            ?.let { runCatching { Size.parseSize(it) }.getOrNull() }
        return PipelineConfig(
            size = size ?: defaults.size,
            preferGpu = intent.getStringExtra("delegate") != "cpu",
            steadyFps = intent.getStringExtra("fps") != "auto",
            showOutline = intent.getBooleanExtra("outline", false),
        )
    }
}
