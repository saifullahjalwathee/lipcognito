package app.lipstick.tryon.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LipLightTest {
    private val lips = FloatArray(2 * LipContours.ALL.size) { 0.5f }
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    @Test
    fun `follows a change of light gradually`() {
        val light = LipLight()
        assertEquals(1f, light.update(lips, 10, 10) { _, _ -> white }, 1e-4f)
        val next = light.update(lips, 10, 10) { _, _ -> black }
        assertTrue("moved to $next", next in 0.8f..0.9f)
        repeat(60) { light.update(lips, 10, 10) { _, _ -> black } }
        assertTrue(light.update(lips, 10, 10) { _, _ -> black } < 0.02f)
    }

    @Test
    fun `starts afresh for a new face`() {
        val light = LipLight()
        light.update(lips, 10, 10) { _, _ -> white }
        light.reset()
        assertEquals(0.01f, light.update(lips, 10, 10) { _, _ -> black }, 1e-4f)
    }

    @Test
    fun `points outside the frame are read from its edge`() {
        val outside = FloatArray(2 * LipContours.ALL.size) { if (it % 2 == 0) 1.2f else -0.3f }
        LipLight().update(outside, 10, 10) { x, y ->
            assertEquals(9, x)
            assertEquals(0, y)
            white
        }
    }
}
