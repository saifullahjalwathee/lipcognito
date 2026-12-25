package app.lipstick.tryon.face

import com.google.mediapipe.tasks.components.containers.Connection
import org.junit.Assert.assertEquals
import org.junit.Test

class LipContoursTest {
    /** Read by reflection: the public copy sits in a class that loads Android-only native code. */
    @Suppress("UNCHECKED_CAST")
    private fun mediaPipeLipEdges(): Set<Set<Int>> {
        val field = Class
            .forName("com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarksConnections")
            .getDeclaredField("FACE_LANDMARKS_LIPS")
        field.isAccessible = true
        return (field.get(null) as Collection<Connection>).map { setOf(it.start(), it.end()) }.toSet()
    }

    private fun loopEdges(loop: IntArray) =
        loop.indices.map { setOf(loop[it], loop[(it + 1) % loop.size]) }.toSet()

    @Test
    fun `loops trace exactly the lip edges MediaPipe defines`() {
        assertEquals(
            mediaPipeLipEdges(),
            loopEdges(LipContours.OUTER) + loopEdges(LipContours.INNER),
        )
    }

    @Test
    fun `loops have equal length and share no points`() {
        assertEquals(LipContours.OUTER.size, LipContours.INNER.size)
        assertEquals(2 * LipContours.SIZE, LipContours.ALL.toSet().size)
    }
}
