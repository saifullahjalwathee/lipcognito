package app.lipstick.tryon.face

/**
 * One face in a picture. Positions run from 0 to 1 across the picture. It never changes once made,
 * so threads can share it.
 */
class Face(
    /** The [LipContours.ALL] points as x, y pairs. */
    val lips: FloatArray,
    /** Left, top, right and bottom. */
    val outline: FloatArray,
    /** Which parts of the face can be seen, or null to paint all of the lips. */
    val mask: FaceMask? = null,
    /** How bright the bare lips are, see [LipLight]. */
    val lipLight: Float = 1f,
) {
    val centerX get() = (outline[0] + outline[2]) / 2
    val centerY get() = (outline[1] + outline[3]) / 2

    /** The shorter side in pixels, which is the face's width whichever way up the picture is. */
    fun width(pictureWidth: Int, pictureHeight: Int) =
        minOf((outline[2] - outline[0]) * pictureWidth, (outline[3] - outline[1]) * pictureHeight)

    fun with(mask: FaceMask?, lipLight: Float) = Face(lips, outline, mask, lipLight)

    /** Whether two searches of one picture found the same face twice. */
    fun isSameAs(other: Face) = centerX in other.outline[0]..other.outline[2] && centerY in other.outline[1]..other.outline[3] ||
        other.centerX in outline[0]..outline[2] && other.centerY in outline[1]..outline[3]
}
