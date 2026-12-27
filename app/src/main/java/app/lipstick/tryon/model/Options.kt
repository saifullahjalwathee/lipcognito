package app.lipstick.tryon.model

import android.content.SharedPreferences
import androidx.core.content.edit
import app.lipstick.tryon.face.Face

/** What the settings button switches on and off. */
data class Options(
    /** Paint everybody, not only one person. */
    val everyFace: Boolean = true,
    /** Leave hands, cups and other things in front of the lips unpainted. */
    val spareHands: Boolean = true,
    /** Save front camera photos the way round they look on screen. */
    val mirrorSelfies: Boolean = true,
    /** Let the camera slow down in dim light, which gives a brighter picture. */
    val brighterInDim: Boolean = false,
    val keepScreenOn: Boolean = true,
) {
    /** The faces in a [width] x [height] picture that should get lipstick. */
    fun choose(faces: List<Face>, width: Int, height: Int): List<Face> {
        val chosen = if (everyFace) faces else listOfNotNull(faces.maxByOrNull { it.width(width, height) })
        return if (spareHands) chosen else chosen.map { it.with(mask = null, it.lipLight) }
    }

    fun save(settings: SharedPreferences) = settings.edit {
        putBoolean("everyFace", everyFace)
        putBoolean("spareHands", spareHands)
        putBoolean("mirrorSelfies", mirrorSelfies)
        putBoolean("brighterInDim", brighterInDim)
        putBoolean("keepScreenOn", keepScreenOn)
    }

    companion object {
        fun load(settings: SharedPreferences): Options {
            val usual = Options()
            return Options(
                settings.getBoolean("everyFace", usual.everyFace),
                settings.getBoolean("spareHands", usual.spareHands),
                settings.getBoolean("mirrorSelfies", usual.mirrorSelfies),
                settings.getBoolean("brighterInDim", usual.brighterInDim),
                settings.getBoolean("keepScreenOn", usual.keepScreenOn),
            )
        }
    }
}
