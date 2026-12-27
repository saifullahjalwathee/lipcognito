package app.lipstick.tryon.ui

import android.Manifest.permission.CAMERA
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.FEATURE_CAMERA
import android.content.pm.PackageManager.FEATURE_CAMERA_FRONT
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lipstick.tryon.R
import app.lipstick.tryon.camera.CameraController
import app.lipstick.tryon.camera.CameraFrame
import app.lipstick.tryon.camera.FrameExchange
import app.lipstick.tryon.camera.Photo
import app.lipstick.tryon.camera.PipelineConfig
import app.lipstick.tryon.model.Look
import app.lipstick.tryon.model.Options
import app.lipstick.tryon.model.SHADES
import app.lipstick.tryon.perf.FrameStats
import app.lipstick.tryon.photo.PhotoSaver
import app.lipstick.tryon.photo.PictureLoader
import app.lipstick.tryon.render.LipstickRenderer
import app.lipstick.tryon.render.OffscreenRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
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
    var picked by remember { mutableStateOf<Uri?>(null) }
    // Android's own picker hands over just the chosen picture, so this needs no permission.
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) picked = uri }
    fun choose() = picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    if (granted || picked != null) {
        Studio(config, showStats, granted, picked, ::choose) { picked = null }
    } else {
        CameraPermission(::choose) { granted = it }
    }
}

@Composable
private fun CameraPermission(onChoose: () -> Unit, onResult: (Boolean) -> Unit) {
    val activity = LocalActivity.current
    var blocked by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        // Android stops showing the prompt after repeated refusals. Only settings can undo that.
        blocked = !allowed && activity?.shouldShowRequestPermissionRationale(CAMERA) == false
        onResult(allowed)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked) request.launch(CAMERA)
        asked = true
    }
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
        TextButton(onClick = onChoose) { Text(stringResource(R.string.choose_picture)) }
    }
}

private fun Activity.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

/** The live view, or the picture at [picked], with the lipstick controls over it. */
@Composable
internal fun Studio(
    config: PipelineConfig,
    showStats: Boolean,
    cameraAllowed: Boolean,
    picked: Uri?,
    onChoose: () -> Unit,
    onClosePicture: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val settings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var options by remember { mutableStateOf(Options.load(settings)) }
    val stats = remember { FrameStats(openedAtNs = Process.getStartUptimeMillis() * 1_000_000) }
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
    val camera = remember { CameraController(context.applicationContext, frames, stats, config, options) }
    val lenses = remember { Lenses(context) }
    var front by rememberSaveable { mutableStateOf(lenses.front) }
    var failed by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var intensity by rememberSaveable { mutableFloatStateOf(0.7f) }
    var custom by remember { mutableStateOf(PickedColor.load(settings)) }
    var saving by remember { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var picture by remember { mutableStateOf<CameraFrame?>(null) }
    var searched by remember { mutableStateOf<Uri?>(null) } // the last one in which faces were looked for
    val searching = picked != null && searched != picked

    LaunchedEffect(selected, custom, intensity) {
        val rgb = if (selected == CUSTOM_SHADE) custom.rgb else SHADES.getOrNull(selected)?.rgb
        renderer.look = rgb?.let { Look(it, intensity) }
        surface.requestRender()
    }
    LaunchedEffect(custom) {
        delay(500) // wait for the finger to settle
        custom.save(settings)
    }
    LaunchedEffect(options) {
        camera.options = options
        options.save(settings)
        surface.keepScreenOn = options.keepScreenOn
    }
    LaunchedEffect(picture, options) {
        renderer.picture = picture?.let { all ->
            CameraFrame(all.bitmap).also { it.faces = options.choose(all.faces, all.bitmap.width, all.bitmap.height) }
        }
        surface.requestRender()
    }

    val scope = rememberCoroutineScope()
    fun toast(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun savePhoto() {
        saving = true
        scope.launch {
            try {
                val look = renderer.look
                val shown = renderer.picture
                val photo = if (shown == null) camera.takePhoto(look) else withContext(Dispatchers.Default) {
                    Photo(OffscreenRenderer.render(shown, look), shown.faces.isNotEmpty())
                }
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

    LaunchedEffect(picked) {
        picture = null
        searched = null
        if (picked == null) return@LaunchedEffect
        try {
            val opened = CameraFrame(withContext(Dispatchers.IO) { PictureLoader.load(context, picked) })
            picture = opened // shown bare at first, because finding everybody takes a moment
            val faces = camera.findFaces(opened)
            picture = CameraFrame(opened.bitmap).also { it.faces = faces }
            searched = picked
            if (faces.isEmpty()) toast(R.string.picture_no_face)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not open the picture", e)
            toast(R.string.picture_failed)
            onClosePicture()
        }
    }
    BackHandler(picked != null, onClosePicture)

    // These two options change how the camera and tracker are set up, so they start again.
    LaunchedEffect(camera, cameraAllowed && picked == null, front, options.everyFace, options.brighterInDim) {
        if (!cameraAllowed || picked != null) return@LaunchedEffect
        failed = false
        try {
            camera.options = options
            camera.start(owner, front)
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not start the camera", e)
            failed = true
        } finally {
            camera.stop()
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
        if (failed && picked == null) {
            Text(stringResource(R.string.camera_failed), Modifier.align(Alignment.Center), Color.White)
        }
        if (searching) CircularProgressIndicator(Modifier.align(Alignment.Center), Color.White)
        ShadePicker(
            selected, { selected = it },
            custom, { custom = it },
            intensity, { intensity = it },
            saving || searching,
            {
                val allowed = context.checkSelfPermission(WRITE_EXTERNAL_STORAGE) == PERMISSION_GRANTED
                if (allowed || !PhotoSaver.needsPermission) savePhoto() else storage.launch(WRITE_EXTERNAL_STORAGE)
            },
            Modifier.align(Alignment.BottomCenter).onSizeChanged {
                renderer.bottomInset = it.height
                surface.requestRender()
            },
        )
        Column(
            Modifier.align(Alignment.TopCenter).onSizeChanged {
                renderer.topInset = it.height
                surface.requestRender()
            },
        ) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (picked != null) RoundButton(R.drawable.ic_close, R.string.close_picture, onClosePicture)
                RoundButton(R.drawable.ic_picture, R.string.choose_picture, onChoose)
                Spacer(Modifier.weight(1f))
                if (picked == null && lenses.both) {
                    RoundButton(R.drawable.ic_flip, R.string.switch_camera) { front = !front }
                }
                RoundButton(R.drawable.ic_settings, R.string.settings) { showSettings = true }
            }
        }
        if (showStats && picked == null) {
            StatsOverlay(stats, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(top = 64.dp))
        }
    }
    if (showSettings) SettingsSheet(options, { options = it }) { showSettings = false }
}

/** Which cameras this phone has. */
private class Lenses(context: Context) {
    val front = context.packageManager.hasSystemFeature(FEATURE_CAMERA_FRONT)
    val both = front && context.packageManager.hasSystemFeature(FEATURE_CAMERA)
}

@Composable
private fun RoundButton(icon: Int, label: Int, onClick: () -> Unit) {
    IconButton(
        onClick,
        colors = IconButtonDefaults.iconButtonColors(Color.Black.copy(alpha = 0.45f), Color.White),
    ) {
        Icon(painterResource(icon), stringResource(label))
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
