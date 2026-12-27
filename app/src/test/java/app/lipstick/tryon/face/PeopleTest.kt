package app.lipstick.tryon.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class PeopleTest {
    private fun face(x: Float, y: Float = 0.5f) = Face(
        FloatArray(2 * LipContours.ALL.size) { if (it % 2 == 0) x else y },
        floatArrayOf(x - 0.05f, y - 0.1f, x + 0.05f, y + 0.1f),
    )

    @Test
    fun `keeps people apart when the order changes`() {
        val people = People()
        val (left, right) = people.follow(listOf(face(0.3f), face(0.7f)), 1280, 720)
        val again = people.follow(listOf(face(0.69f), face(0.31f)), 1280, 720)
        assertSame(right, again[0])
        assertSame(left, again[1])
    }

    @Test
    fun `gives two close faces to the nearest person each`() {
        val people = People()
        val (a, b) = people.follow(listOf(face(0.50f), face(0.56f)), 1280, 720)
        val again = people.follow(listOf(face(0.52f), face(0.58f)), 1280, 720)
        assertEquals("two faces must never share a person", 2, again.toSet().size)
        assertTrue(again.toSet() == setOf(a, b))
    }

    @Test
    fun `someone new, someone lost and someone far away are new people`() {
        val people = People()
        val first = people.follow(listOf(face(0.3f)), 1280, 720).single()
        first.mask = ByteArray(0)
        val both = people.follow(listOf(face(0.8f), face(0.3f)), 1280, 720)
        assertNotSame(first, both[0])
        assertSame(first, both[1])
        assertEquals("an unchecked face has no mask", null, both[0].mask)
        people.follow(emptyList(), 1280, 720)
        assertNotSame(first, people.follow(listOf(face(0.3f)), 1280, 720).single())
    }

    @Test
    fun `a group lasts until someone has been alone for a while`() {
        val company = Company()
        assertFalse(company.isGroup)
        company.join()
        repeat(29) { assertTrue(company.staysAfter(1)) }
        assertTrue("seen again, so counting starts over", company.staysAfter(2))
        repeat(29) { assertTrue(company.staysAfter(1)) }
        assertFalse(company.staysAfter(0))
        assertTrue("still one until the other tracker takes over", company.isGroup)
        company.leave()
        assertFalse(company.isGroup)
    }

    @Test
    fun `steadying removes shake but keeps up with movement`() {
        val steadier = Steadier()
        val random = Random(1)
        val frameNs = 33_000_000L
        // In shares of a 250 px wide face: half a pixel of shake, then 4 px a frame.
        fun shake() = (random.nextFloat() - 0.5f) / 250
        var shaken = 0f
        var steadied = 0f
        var lastRaw = 0f
        var last = 0f
        for (i in 0 until 90) {
            val raw = shake()
            val out = steadier.update(floatArrayOf(raw, 0f), 1f, 1f, i * frameNs + 1)[0]
            if (i > 30) {
                shaken += abs(raw - lastRaw)
                steadied += abs(out - last)
            }
            lastRaw = raw
            last = out
        }
        assertTrue("shake went from $shaken to $steadied", steadied < shaken / 4)
        for (i in 90 until 120) {
            val raw = (i - 89) * 4f / 250
            val out = steadier.update(floatArrayOf(raw, 0f), 1f, 1f, i * frameNs + 1)[0]
            if (i > 100) assertTrue("${(raw - out) * 250} px behind", raw - out < 2f / 250)
        }
    }

    @Test
    fun `starts afresh after a pause`() {
        val steadier = Steadier()
        steadier.update(floatArrayOf(0f, 0f), 1f, 1f, 1)
        assertEquals(0.9f, steadier.update(floatArrayOf(0.9f, 0f), 1f, 1f, 3_000_000_000L)[0], 0f)
    }
}
