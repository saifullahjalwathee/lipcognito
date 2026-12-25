package app.lipstick.tryon.ui

import android.Manifest.permission.CAMERA
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lipstick.tryon.R
import app.lipstick.tryon.camera.CameraController
import app.lipstick.tryon.camera.FrameExchange
import app.lipstick.tryon.camera.PipelineConfig
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.SHADES
import app.lipstick.tryon.perf.FrameStats
import app.lipstick.tryon.photo.PhotoSaver
import app.lipstick.tryon.render.LipstickRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "TryOnScreen"

@Composable
fun TryOnScreen(config: PipelineConfig, showStats: Boolean) {
    val context = LocalContext.current
    fun allowed() = context.checkSelfPermission(CAMERA) == PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    // The answer can also change in the system settings while the app is in the background.
    LifecycleResumeEffect(Unit) {
        granted = allowed()
        onPauseOrDispose {}
    }
    if (granted) LiveView(config, showStats) else CameraPermission { granted = it }
}

@Composable
private fun CameraPermission(onResult: (Boolean) -> Unit) {
    val activity = LocalActivity.current
    var blocked by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        // Android stops showing the prompt after repeated refusals. Only settings can undo that.
        blocked = !allowed && activity?.shouldShowRequestPermissionRationale(CAMERA) == false
        onResult(allowed)
    }
    LaunchedEffect(Unit) { request.launch(CAMERA) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.camera_needed), color = Color.White, textAlign = TextAlign.Center)
        if (blocked) {
            Button(onClick = { activity?.openAppSettings() }) { Text(stringResource(R.string.open_settings)) }
        } else {
            Button(onClick = { request.launch(CAMERA) }) { Text(stringResource(R.string.allow_camera)) }
        }
    }
}

private fun Activity.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

@Composable
private fun LiveView(config: PipelineConfig, showStats: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val stats = remember { FrameStats() }
    val frames = remember { FrameExchange() }
    val renderer = remember { LipstickRenderer(frames, stats, config.showOutline) }
    val surface = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            frames.onFrameReady = ::requestRender
        }
    }
    val camera = remember { CameraController(context.applicationContext, frames, stats, config) }
    var failed by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var intensity by rememberSaveable { mutableFloatStateOf(0.7f) }
    val settings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var custom by remember { mutableStateOf(PickedColor.load(settings)) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(selected, custom, intensity) {
        val rgb = if (selected == CUSTOM_SHADE) custom.rgb else SHADES.getOrNull(selected)?.rgb
        renderer.look = rgb?.let { Look(it, intensity) }
        surface.requestRender()
    }
    LaunchedEffect(custom) {
        delay(500) // wait for the finger to settle
        custom.save(settings)
    }

    val scope = rememberCoroutineScope()
    fun toast(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun savePhoto() {
        saving = true
        scope.launch {
            try {
                val look = renderer.look
                val photo = camera.takePhoto(look)
                withContext(Dispatchers.IO) { PhotoSaver.save(context, photo.picture) }
                toast(if (look == null || photo.hasFace) R.string.photo_saved else R.string.photo_saved_bare)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Could not save the photo", e)
                toast(R.string.photo_failed)
            } finally {
                saving = false
            }
        }
    }
    val storage = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        if (allowed) savePhoto() else toast(R.string.photo_permission)
    }

    LaunchedEffect(camera) {
        try {
            camera.start(owner)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not start the camera", e)
            failed = true
        }
    }
    DisposableEffect(camera) { onDispose(camera::close) }
    LifecycleResumeEffect(surface) {
        stats.reset()
        surface.onResume()
        onPauseOrDispose { surface.onPause() }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ surface }, Modifier.fillMaxSize())
        if (failed) {
            Text(stringResource(R.string.camera_failed), Modifier.align(Alignment.Center), Color.White)
        }
        ShadePicker(
            selected, { selected = it },
            custom, { custom = it },
            intensity, { intensity = it },
            saving,
            {
                val allowed = context.checkSelfPermission(WRITE_EXTERNAL_STORAGE) == PERMISSION_GRANTED
                if (allowed || !PhotoSaver.needsPermission) savePhoto() else storage.launch(WRITE_EXTERNAL_STORAGE)
            },
            Modifier.align(Alignment.BottomCenter),
        )
        if (showStats) StatsOverlay(stats, Modifier.align(Alignment.TopStart).safeDrawingPadding())
    }
}

/** Shows timings and writes them to the log, where a speed test can collect them. */
@Composable
private fun StatsOverlay(stats: FrameStats, modifier: Modifier) {
    val power = LocalContext.current.getSystemService(PowerManager::class.java)
    var text by remember { mutableStateOf("") }
    LaunchedEffect(stats) {
        while (true) {
            delay(1000)
            val summary = stats.summary() ?: continue
            val heat = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else -1
            text = summary.toString().replace(' ', '\n')
            Log.i("FrameStats", "$summary heat=$heat")
        }
    }
    Text(text, modifier.padding(8.dp), Color.Green, fontFamily = FontFamily.Monospace)
}
