package app.lipstick.tryon.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import java.io.IOException
import kotlin.math.sqrt

/** Opens a picture from the phone, upright and no larger than the app can paint. */
object PictureLoader {
    /** The same as a photo taken in the app. Larger ones need several hundred megabytes of memory. */
    private const val MOST_PIXELS = 3840 * 2160

    /** The longest side every phone's graphics chip can handle, for very wide panoramas. */
    private const val LONGEST_SIDE = 4096

    @Throws(IOException::class)
    fun load(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val picture = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // the default cannot be read by the tracker
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val size = fit(info.size.width, info.size.height)
            decoder.setTargetSize(size.width, size.height)
        }
        if (picture.config == Bitmap.Config.ARGB_8888 && !picture.hasAlpha()) return picture
        // See-through parts would turn black in a saved photo, so put white behind them.
        val solid = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        Canvas(solid).apply {
            drawColor(Color.WHITE)
            drawBitmap(picture, 0f, 0f, null)
        }
        picture.recycle()
        return solid
    }

    private fun fit(width: Int, height: Int): Size {
        val scale = minOf(
            1.0,
            sqrt(MOST_PIXELS.toDouble() / (width.toDouble() * height)),
            LONGEST_SIDE.toDouble() / maxOf(width, height),
        )
        return Size(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
    }
}
