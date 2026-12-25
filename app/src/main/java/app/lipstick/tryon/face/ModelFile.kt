package app.lipstick.tryon.face

import android.content.Context
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import java.nio.channels.FileChannel

/**
 * Reads a model straight from the installed app. Given only a name, MediaPipe copies the model to a
 * cache file and overwrites that file each time it is loaded. If the model is in use at that moment,
 * for example when a photo is taken during the live view, the app crashes.
 */
internal fun modelOptions(context: Context, asset: String, delegate: Delegate): BaseOptions {
    val model = context.assets.openFd(asset).use { file ->
        file.createInputStream().channel.use {
            it.map(FileChannel.MapMode.READ_ONLY, file.startOffset, file.declaredLength)
        }
    }
    return BaseOptions.builder().setModelAssetBuffer(model).setDelegate(delegate).build()
}
