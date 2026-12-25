package app.lipstick.tryon.face

/** Finds an upright square around the face: the part of a frame that [FaceMasker] looks at. */
object FaceCrop {
    /** Room around the face, so the model can also see what a hand or cup is attached to. */
    private const val MARGIN = 1.8f

    /**
     * Column-major 3x3 matrix from frame coordinates (0 to 1) to coordinates in the square (0 to 1).
     * [face] is left, top, right, bottom. [rotationDegrees] is the clockwise turn that makes the
     * frame upright.
     */
    fun frameToCrop(face: FloatArray, frameWidth: Int, frameHeight: Int, rotationDegrees: Int): FloatArray {
        val centerX = (face[0] + face[2]) / 2 * frameWidth
        val centerY = (face[1] + face[3]) / 2 * frameHeight
        val side = MARGIN * maxOf((face[2] - face[0]) * frameWidth, (face[3] - face[1]) * frameHeight, 1f)
        // Where one step right in the frame goes in the upright square. One step down follows from it.
        val (rightX, rightY) = when (rotationDegrees) {
            0 -> 1f to 0f
            90 -> 0f to 1f
            180 -> -1f to 0f
            270 -> 0f to -1f
            else -> throw IllegalArgumentException("Unsupported rotation: $rotationDegrees")
        }
        val downX = -rightY
        val downY = rightX
        return floatArrayOf(
            rightX * frameWidth / side, rightY * frameWidth / side, 0f,
            downX * frameHeight / side, downY * frameHeight / side, 0f,
            0.5f - (rightX * centerX + downX * centerY) / side,
            0.5f - (rightY * centerX + downY * centerY) / side, 1f,
        )
    }
}
