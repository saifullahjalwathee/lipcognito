package app.lipstick.tryon.face

/**
 * Where bare face is visible, as opposed to a hand, a cup, hair or background.
 *
 * [pixels] holds [SIZE] rows of [SIZE] values, from 0 (covered) to 255 (face), over a [FaceCrop].
 */
class FaceMask(val pixels: ByteArray, val frameToMask: FloatArray) {
    /** How much of the lips can be seen, from 0 to 1. [lips] holds the [LipContours.ALL] points. */
    fun visibleLips(lips: FloatArray): Float {
        val n = LipContours.SIZE
        // Halfway between the outer and inner edge is the middle of the lip.
        val seen = (0 until n).count { i ->
            isFace((lips[2 * i] + lips[2 * (n + i)]) / 2, (lips[2 * i + 1] + lips[2 * (n + i) + 1]) / 2)
        }
        return seen.toFloat() / n
    }

    private fun isFace(x: Float, y: Float): Boolean {
        val m = frameToMask
        val column = ((m[0] * x + m[3] * y + m[6]) * SIZE).toInt().coerceIn(0, SIZE - 1)
        val row = ((m[1] * x + m[4] * y + m[7]) * SIZE).toInt().coerceIn(0, SIZE - 1)
        return (pixels[row * SIZE + column].toInt() and 0xFF) >= 128
    }

    companion object {
        const val SIZE = 256

        /** Shows no lipstick at all, for a face that has not been checked yet. */
        val COVERED = ByteArray(SIZE * SIZE)
    }
}
