package app.lipstick.tryon.face

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceMaskTest {
    private val wholeFrame = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    /** Lip points spread evenly from left to right along the middle of the frame. */
    private val lips = FloatArray(2 * LipContours.ALL.size) { i ->
        if (i % 2 == 0) (i / 2 % LipContours.SIZE + 0.5f) / LipContours.SIZE else 0.5f
    }

    private fun visible(maskAt: (column: Int) -> Int) = FaceMask(
        ByteArray(FaceMask.SIZE * FaceMask.SIZE) { maskAt(it % FaceMask.SIZE).toByte() }, wholeFrame,
    ).visibleLips(lips)

    @Test
    fun `reports how much of the lips can be seen`() {
        assertEquals(1f, visible { 255 }, 0f)
        assertEquals(0f, visible { 0 }, 0f)
        assertEquals(0.5f, visible { if (it < FaceMask.SIZE / 2) 255 else 0 }, 0f)
    }

    @Test
    fun `an unchecked face counts as covered`() {
        assertEquals(0f, FaceMask(FaceMask.COVERED, wholeFrame).visibleLips(lips), 0f)
    }
}
