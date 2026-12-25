package app.lipstick.tryon.face

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceCropTest {
    private fun FloatArray.map(x: Float, y: Float) = listOf(
        this[0] * x + this[3] * y + this[6],
        this[1] * x + this[4] * y + this[7],
    )

    /** A 1000x500 frame with a 200x100 px face in its centre, so the square is 360 px wide. */
    private fun crop(rotation: Int) = FaceCrop.frameToCrop(floatArrayOf(0.4f, 0.4f, 0.6f, 0.6f), 1000, 500, rotation)

    private fun check(rotation: Int, rightEdge: List<Float>, bottomEdge: List<Float>) {
        val m = crop(rotation)
        for ((expected, actual) in listOf(
            listOf(0.5f, 0.5f) to m.map(0.5f, 0.5f),
            rightEdge to m.map(0.68f, 0.5f), // 180 px right of the centre
            bottomEdge to m.map(0.5f, 0.86f), // 180 px below it
        )) {
            assertEquals(expected[0], actual[0], 1e-4f)
            assertEquals(expected[1], actual[1], 1e-4f)
        }
    }

    @Test
    fun `turns the face upright in every rotation`() {
        check(0, rightEdge = listOf(1f, 0.5f), bottomEdge = listOf(0.5f, 1f))
        check(90, rightEdge = listOf(0.5f, 1f), bottomEdge = listOf(0f, 0.5f))
        check(180, rightEdge = listOf(0f, 0.5f), bottomEdge = listOf(0.5f, 0f))
        check(270, rightEdge = listOf(0.5f, 0f), bottomEdge = listOf(1f, 0.5f))
    }
}
