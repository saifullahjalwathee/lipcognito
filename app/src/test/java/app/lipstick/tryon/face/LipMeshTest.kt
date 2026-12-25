package app.lipstick.tryon.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class LipMeshTest {
    private val width = 1280
    private val height = 720

    /** An oval mouth in the middle of the frame, sized in pixels. */
    private fun mouth(openHeight: Float): FloatArray {
        val lips = FloatArray(2 * LipContours.ALL.size)
        for (i in 0 until LipContours.SIZE) {
            val angle = PI + 2 * PI * i / LipContours.SIZE
            fun put(at: Int, rx: Float, ry: Float) {
                lips[2 * at] = 0.5f + (rx * cos(angle)).toFloat() / width
                lips[2 * at + 1] = 0.5f - (ry * sin(angle)).toFloat() / height
            }
            put(i, 100f, 40f)
            put(LipContours.SIZE + i, 80f, openHeight / 2)
        }
        return lips
    }

    /** Coverage at a point given in pixels from the middle of the mouth, or 0 where nothing is drawn. */
    private fun LipMesh.coverageAt(px: Float, py: Float): Float {
        val x = 0.5f + px / width
        val y = 0.5f + py / height
        for (band in 0 until LipMesh.BANDS) {
            for (t in 0 until LipMesh.VERTICES_PER_BAND - 2) {
                val v = List(3) { (band * LipMesh.VERTICES_PER_BAND + t + it) * LipMesh.FLOATS_PER_VERTEX }
                val (ax, ay) = vertices[v[0]] to vertices[v[0] + 1]
                val (bx, by) = vertices[v[1]] to vertices[v[1] + 1]
                val (cx, cy) = vertices[v[2]] to vertices[v[2] + 1]
                val area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
                if (area == 0f) continue
                val wb = ((x - ax) * (cy - ay) - (cx - ax) * (y - ay)) / area
                val wc = ((bx - ax) * (y - ay) - (x - ax) * (by - ay)) / area
                val wa = 1 - wb - wc
                if (wa >= -1e-4f && wb >= -1e-4f && wc >= -1e-4f) {
                    return wa * vertices[v[0] + 2] + wb * vertices[v[1] + 2] + wc * vertices[v[2] + 2]
                }
            }
        }
        return 0f
    }

    @Test
    fun `open mouth is left bare and lips are covered`() {
        val mesh = LipMesh().apply { update(mouth(openHeight = 40f), width, height) }
        assertEquals("inside the mouth", 0f, mesh.coverageAt(0f, 0f), 0f)
        assertEquals("upper lip", 1f, mesh.coverageAt(0f, -30f), 1e-3f)
        assertEquals("lower lip", 1f, mesh.coverageAt(0f, 30f), 1e-3f)
        assertEquals("skin", 0f, mesh.coverageAt(0f, 50f), 0f)
    }

    @Test
    fun `closed lips have no bare line between them`() {
        val mesh = LipMesh().apply { update(mouth(openHeight = 1f), width, height) }
        for (y in listOf(-3f, -1f, 1f, 3f)) assertTrue("at $y", mesh.coverageAt(10f, y) > 0.95f)
    }

    @Test
    fun `teeth are only expected beside an open mouth`() {
        fun teeth(openHeight: Float) = LipMesh().apply { update(mouth(openHeight), width, height) }
            .vertices.filterIndexed { i, _ -> i % LipMesh.FLOATS_PER_VERTEX == 3 }
        assertTrue(teeth(openHeight = 1f).all { it == 0f })
        assertEquals(setOf(0f, 1f), teeth(openHeight = 40f).toSet())
    }

    @Test
    fun `the outer edge fades evenly over the lip line`() {
        val mesh = LipMesh().apply { update(mouth(openHeight = 40f), width, height) }
        assertEquals(0.5f, mesh.coverageAt(0f, 40f), 0.05f)
        // Same softness in both directions, although the frame is wider than it is tall.
        assertEquals(mesh.coverageAt(0f, 42f), mesh.coverageAt(102f, 0f), 0.05f)
    }

    @Test
    fun `lips squeezed to nothing still give usable numbers`() {
        val mesh = LipMesh().apply { update(FloatArray(2 * LipContours.ALL.size) { 0.5f }, width, height) }
        assertTrue(mesh.vertices.all { it.isFinite() })
    }
}
