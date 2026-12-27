package app.lipstick.tryon.model

import app.lipstick.tryon.face.Face
import app.lipstick.tryon.face.FaceMask
import app.lipstick.tryon.face.LipContours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class OptionsTest {
    private fun face(size: Float) = Face(
        FloatArray(2 * LipContours.ALL.size), floatArrayOf(0f, 0f, size, size), FaceMask(FaceMask.COVERED, FloatArray(9)), 0.3f,
    )

    private val faces = listOf(face(0.1f), face(0.3f), face(0.2f))

    @Test
    fun `everybody by default`() = assertSame(faces, Options().choose(faces, 100, 100))

    @Test
    fun `only the largest face when asked`() {
        assertSame(faces[1], Options(everyFace = false).choose(faces, 100, 100).single())
        assertEquals(0, Options(everyFace = false).choose(emptyList(), 100, 100).size)
    }

    @Test
    fun `hands are painted over when asked`() {
        val painted = Options(spareHands = false).choose(faces, 100, 100)
        assertEquals(3, painted.size)
        assertNull(painted[0].mask)
        assertEquals(0.3f, painted[0].lipLight, 0f)
    }
}
