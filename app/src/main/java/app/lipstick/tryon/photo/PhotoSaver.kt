package app.lipstick.tryon.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore.Images.Media
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Saves pictures to the phone's gallery. */
object PhotoSaver {
    /** Before Android 10, saving to the gallery needs the storage permission. */
    val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    fun save(context: Context, photo: Bitmap) {
        val name = "Lipstick_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"))
        val details = ContentValues().apply {
            put(Media.DISPLAY_NAME, "$name.jpg")
            put(Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Lipstick Try-On")
                put(Media.IS_PENDING, 1) // hidden from the gallery until it is complete
            }
        }
        val gallery = context.contentResolver
        val uri = gallery.insert(Media.EXTERNAL_CONTENT_URI, details) ?: throw IOException("The gallery refused the photo")
        try {
            val written = gallery.openOutputStream(uri)?.use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            if (written != true) throw IOException("The photo could not be written")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                gallery.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            gallery.delete(uri, null, null)
            throw e
        }
    }
}
