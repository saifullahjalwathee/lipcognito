package app.lipstick.tryon.render

/** Places a camera frame on screen: turned upright, optionally mirrored, filling the view. */
object FrameTransform {
    /**
     * Returns a column-major 3x3 matrix from frame coordinates (0 to 1, y down) to OpenGL clip space.
     * [rotationDegrees] is the clockwise turn that makes the frame upright. The part of the frame
     * that does not fit the view is cropped equally on both sides.
     */
    fun frameToClip(
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int,
        mirror: Boolean,
        viewWidth: Int,
        viewHeight: Int,
    ): FloatArray {
        // Upright position: ux = a*x + b*y + c, uy = d*x + e*y + f
        var (a, b, c) = when (rotationDegrees) {
            0 -> Triple(1f, 0f, 0f)
            90 -> Triple(0f, -1f, 1f)
            180 -> Triple(-1f, 0f, 1f)
            270 -> Triple(0f, 1f, 0f)
            else -> throw IllegalArgumentException("Unsupported rotation: $rotationDegrees")
        }
        val (d, e, f) = when (rotationDegrees) {
            0 -> Triple(0f, 1f, 0f)
            90 -> Triple(1f, 0f, 0f)
            180 -> Triple(0f, -1f, 1f)
            else -> Triple(-1f, 0f, 1f)
        }
        if (mirror) {
            a = -a
            b = -b
            c = 1f - c
        }

        val sideways = rotationDegrees % 180 != 0
        val frameAspect =
            if (sideways) frameHeight.toFloat() / frameWidth else frameWidth.toFloat() / frameHeight
        val viewAspect = viewWidth.toFloat() / viewHeight
        val sx = maxOf(1f, frameAspect / viewAspect)
        val sy = maxOf(1f, viewAspect / frameAspect)

        return floatArrayOf(
            2 * a * sx, -2 * d * sy, 0f,
            2 * b * sx, -2 * e * sy, 0f,
            (2 * c - 1) * sx, (1 - 2 * f) * sy, 1f,
        )
    }
}
