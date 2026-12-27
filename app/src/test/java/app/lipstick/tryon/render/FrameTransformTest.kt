package app.lipstick.tryon.render

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameTransformTest {
    private fun FloatArray.map(x: Float, y: Float) = listOf(
        this[0] * x + this[3] * y + this[6],
        this[1] * x + this[4] * y + this[7],
    )

    private fun assertPoint(x: Float, y: Float, actual: List<Float>) {
        assertEquals("x", x, actual[0], 1e-5f)
        assertEquals("y", y, actual[1], 1e-5f)
    }

    /** Where the frame's top-left and top-right corners land on a view of the same shape. */
    private fun check(rotation: Int, mirror: Boolean, topLeft: Pair<Float, Float>, topRight: Pair<Float, Float>) {
        val sideways = rotation % 180 != 0
        val m = FrameTransform.frameToClip(
            1280, 720, rotation, mirror, if (sideways) 720 else 1280, if (sideways) 1280 else 720,
        )
        assertPoint(topLeft.first, topLeft.second, m.map(0f, 0f))
        assertPoint(topRight.first, topRight.second, m.map(1f, 0f))
        assertPoint(0f, 0f, m.map(0.5f, 0.5f))
    }

    @Test
    fun `turns the frame clockwise`() {
        check(0, false, -1f to 1f, 1f to 1f)
        check(90, false, 1f to 1f, 1f to -1f)
        check(180, false, 1f to -1f, -1f to -1f)
        check(270, false, -1f to -1f, -1f to 1f)
    }

    @Test
    fun `mirroring swaps left and right on screen in every rotation`() {
        check(0, true, 1f to 1f, -1f to 1f)
        check(90, true, -1f to 1f, -1f to -1f)
        check(180, true, -1f to -1f, 1f to -1f)
        check(270, true, 1f to -1f, 1f to 1f)
    }

    @Test
    fun `fills a taller view by cropping the sides`() {
        // Upright 720x1280 on 720x1600: scaled up 1.25 times to match the height.
        val m = FrameTransform.frameToClip(1280, 720, 90, false, 720, 1600)
        assertPoint(1.25f, 1f, m.map(0f, 0f))
    }

    @Test
    fun `fills a wider view by cropping top and bottom`() {
        val m = FrameTransform.frameToClip(1000, 1000, 0, false, 2000, 1000)
        assertPoint(-1f, 2f, m.map(0f, 0f))
    }

    @Test
    fun `shows all of a picture with room to spare`() {
        val tall = FrameTransform.frameToClip(1000, 1000, 0, false, 500, 1000, fit = true)
        assertPoint(-1f, 0.5f, tall.map(0f, 0f))
        assertPoint(1f, -0.5f, tall.map(1f, 1f))
        val wide = FrameTransform.frameToClip(1000, 1000, 0, false, 1000, 500, fit = true)
        assertPoint(-0.5f, 1f, wide.map(0f, 0f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects a rotation that is not a quarter turn`() {
        FrameTransform.frameToClip(1280, 720, 45, false, 720, 1280)
    }
}
