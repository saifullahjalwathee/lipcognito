package app.lipstick.tryon.face

import kotlin.math.hypot

/**
 * Turns the lip points into triangles, each corner carrying how strongly to colour there.
 *
 * Three bands run around the mouth: a soft outer edge, the lip itself, and a soft inner edge. The
 * mouth opening is never covered. When the lips are closed the inner edge stays solid, because
 * fading it would leave a bare line where they meet.
 */
class LipMesh {
    /**
     * For each corner: x, y (0 to 1 across the frame), coverage (0 to 1), and how likely it is that
     * teeth show there (0 to 1). Laid out as [BANDS] triangle strips in a row.
     */
    val vertices = FloatArray(BANDS * VERTICES_PER_BAND * FLOATS_PER_VERTEX)

    private val rings = Array(BANDS + 1) { FloatArray(2 * LipContours.SIZE) }

    /** [lips] holds the [LipContours.ALL] points as x, y pairs from 0 to 1. */
    fun update(lips: FloatArray, frameWidth: Int, frameHeight: Int) {
        val n = LipContours.SIZE
        val w = frameWidth.toFloat()
        val h = frameHeight.toFloat()
        // Distances are measured in pixels: the frame is not square, so 0-to-1 units would skew them.
        fun distance(a: Int, b: Int) =
            hypot((lips[2 * a] - lips[2 * b]) * w, (lips[2 * a + 1] - lips[2 * b + 1]) * h)

        val mouthWidth = distance(0, n / 2)
        val opening = distance(n + n / 4, n + 3 * n / 4)
        val innerCoverage = 1 - smoothStep(0.02f, 0.06f, opening / maxOf(mouthWidth, 1f))

        for (i in 0 until n) {
            val outerX = lips[2 * i] * w
            val outerY = lips[2 * i + 1] * h
            val innerX = lips[2 * (n + i)] * w
            val innerY = lips[2 * (n + i) + 1] * h
            val thickness = hypot(outerX - innerX, outerY - innerY)
            val soft = minOf(SOFTNESS * mouthWidth, 0.35f * thickness)
            val stepX = if (thickness > 0) (outerX - innerX) / thickness * soft else 0f
            val stepY = if (thickness > 0) (outerY - innerY) / thickness * soft else 0f
            put(0, i, (outerX + stepX) / w, (outerY + stepY) / h)
            put(1, i, (outerX - stepX) / w, (outerY - stepY) / h)
            put(2, i, (innerX + stepX) / w, (innerY + stepY) / h)
            put(3, i, innerX / w, innerY / h)
        }

        var at = 0
        for (band in 0 until BANDS) {
            for (i in 0..n) {
                for (ring in band..band + 1) {
                    vertices[at++] = rings[ring][2 * (i % n)]
                    vertices[at++] = rings[ring][2 * (i % n) + 1]
                    vertices[at++] = when (ring) {
                        0 -> 0f
                        3 -> innerCoverage
                        else -> 1f
                    }
                    // Only an open mouth shows teeth, and only beside the opening. Elsewhere a pale
                    // spot is shine on the lip, which has to be coloured.
                    vertices[at++] = if (ring >= 2) 1 - innerCoverage else 0f
                }
            }
        }
    }

    private fun put(ring: Int, i: Int, x: Float, y: Float) {
        rings[ring][2 * i] = x
        rings[ring][2 * i + 1] = y
    }

    companion object {
        const val FLOATS_PER_VERTEX = 4
        const val BANDS = 3
        val VERTICES_PER_BAND = 2 * (LipContours.SIZE + 1)

        /** Half the width of the soft edge, as a share of the mouth's width. */
        private const val SOFTNESS = 0.025f

        private fun smoothStep(from: Float, to: Float, x: Float): Float {
            val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
    }
}
