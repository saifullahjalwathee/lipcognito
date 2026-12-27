package app.lipstick.tryon.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAreasTest {
    /** A face [width] pixels wide in the middle of ([x], [y]), in a picture or area of the given size. */
    private fun face(x: Float, y: Float, width: Float, inWidth: Int, inHeight: Int) = Face(
        FloatArray(2 * LipContours.ALL.size) { if (it % 2 == 0) x / inWidth else y / inHeight },
        floatArrayOf(
            (x - width / 2) / inWidth, (y - 0.65f * width) / inHeight, (x + width / 2) / inWidth, (y + 0.65f * width) / inHeight,
        ),
    )

    @Test
    fun `every face in a picture is whole in a part small enough to find it`() {
        for ((width, height) in listOf(3264 to 2448, 2448 to 3264, 3840 to 2160, 4096 to 1000)) {
            val areas = SearchAreas.ofPicture(width, height)
            assertEquals(Area(0, 0, width, height), areas.first())
            assertTrue(areas.all { it.left >= 0 && it.top >= 0 && it.left + it.width <= width && it.top + it.height <= height })
            val size = 0.03f * maxOf(width, height)
            for (x in 100..width - 100 step 37) for (y in 100..height - 100 step 37) {
                val found = areas.any {
                    size >= 0.09f * maxOf(it.width, it.height) &&
                        x - size / 2 > it.left + 0.02f * it.width - 1 && x + size / 2 < it.left + 0.98f * it.width + 1 &&
                        y - 0.65f * size > it.top + 0.02f * it.height - 1 && y + 0.65f * size < it.top + 0.98f * it.height + 1 ||
                        // Beside the picture's own edge there is nothing to cut off.
                        size >= 0.09f * maxOf(it.width, it.height) && it.keep(
                            listOf(face((x - it.left).toFloat(), (y - it.top).toFloat(), size, it.width, it.height)), width, height,
                        ).isNotEmpty()
                }
                assertTrue("a face at $x, $y in $width x $height is always cut", found)
            }
        }
    }

    @Test
    fun `a closer look stays within the picture`() {
        assertEquals(Area(435, 335, 130, 130), SearchAreas.around(face(500f, 400f, 50f, 1000, 800), 1000, 800))
        assertEquals(Area(0, 0, 75, 65), SearchAreas.around(face(10f, 0f, 50f, 1000, 800), 1000, 800))
        assertEquals(Area(935, 735, 65, 65), SearchAreas.around(face(1000f, 800f, 50f, 1000, 800), 1000, 800))
    }

    @Test
    fun `small pictures are not cut into tiny parts`() {
        assertEquals(1, SearchAreas.ofPicture(600, 400).size)
        assertTrue(SearchAreas.ofPicture(1200, 900).all { it.width >= 320 })
    }

    @Test
    fun `faces are placed in the whole picture`() {
        val placed = Area(600, 200, 400, 400).keep(listOf(face(100f, 300f, 50f, 400, 400)), 1000, 800).single()
        assertEquals(0.7f, placed.centerX, 1e-5f)
        assertEquals(500f / 800, placed.centerY, 1e-5f)
        assertEquals(0.7f, placed.lips[0], 1e-5f)
        assertEquals(500f / 800, placed.lips[1], 1e-5f)
        assertEquals(50f, placed.width(1000, 800), 0.01f)
    }

    @Test
    fun `a face cut off inside the picture is left to the neighbouring part`() {
        val atRightEdge = face(395f, 200f, 60f, 400, 400)
        assertEquals(0, Area(0, 0, 400, 400).keep(listOf(atRightEdge), 1000, 400).size)
        assertEquals("nothing more to see beyond the picture itself", 1, Area(600, 0, 400, 400).keep(listOf(atRightEdge), 1000, 400).size)
    }

    @Test
    fun `a face found twice counts once`() {
        val whole = Area(0, 0, 1000, 1000)
        val first = whole.keep(listOf(face(500f, 500f, 100f, 1000, 1000)), 1000, 1000)
        val again = face(505f, 498f, 104f, 1000, 1000)
        val neighbour = face(620f, 500f, 100f, 1000, 1000)
        assertEquals(2, whole.keep(listOf(again, neighbour), 1000, 1000, first).size)
    }

    @Test
    fun `live search tries every part until somebody is found, and stays there`() {
        val search = LiveSearch()
        val tried = mutableSetOf<Area>()
        repeat(6) {
            tried += search.area(1280, 720)
            search.report(emptyList(), 1280, 720)
        }
        assertEquals(setOf(Area(0, 0, 1280, 720)) + SearchAreas.ofFrame(1280, 720), tried)

        search.report(emptyList(), 1280, 720)
        val small = search.area(1280, 720)
        assertEquals(720, small.width)
        // The wider one is about the smallest that the finder needs in the whole frame for some people.
        for (width in listOf(80f, 160f)) {
            repeat(5) {
                search.report(listOf(face(640f, 360f, width, 1280, 720)), 1280, 720)
                assertEquals(small, search.area(1280, 720))
            }
        }
        search.report(listOf(face(640f, 360f, 200f, 1280, 720)), 1280, 720)
        assertEquals("someone near shows up in the whole frame", 1280, search.area(1280, 720).width)
    }
}
