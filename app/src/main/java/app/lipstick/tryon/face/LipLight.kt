package app.lipstick.tryon.face

import kotlin.math.pow

/**
 * Follows how bright the bare lips are, so a shade looks alike on lighter and darker lips.
 *
 * The value moves gradually. Judging every frame alone would make the lipstick flicker.
 */
class LipLight {
    private var smoothed = 0f

    /** Returns linear brightness from 0 to 1. [pixel] reads a frame pixel as 0xAARRGGBB. */
    fun update(lips: FloatArray, width: Int, height: Int, pixel: (x: Int, y: Int) -> Int): Float {
        val n = LipContours.SIZE
        val samples = FloatArray(n) { i ->
            // Halfway between the outer and inner edge is always lip, never teeth or skin.
            val x = (lips[2 * i] + lips[2 * (n + i)]) / 2 * width
            val y = (lips[2 * i + 1] + lips[2 * (n + i) + 1]) / 2 * height
            brightness(pixel(x.toInt().coerceIn(0, width - 1), y.toInt().coerceIn(0, height - 1)))
        }
        samples.sort()
        val now = maxOf(samples[n / 2], DARKEST)
        smoothed = if (smoothed == 0f) now else smoothed + (now - smoothed) * FOLLOW
        return smoothed
    }

    /** Call when the face is lost, so the next one is judged afresh. */
    fun reset() {
        smoothed = 0f
    }

    private fun brightness(argb: Int): Float {
        fun linear(shift: Int) = ((argb shr shift and 0xFF) / 255f).pow(2.2f)
        return 0.2126f * linear(16) + 0.7152f * linear(8) + 0.0722f * linear(0)
    }

    private companion object {
        const val FOLLOW = 0.15f
        const val DARKEST = 0.01f
    }
}
