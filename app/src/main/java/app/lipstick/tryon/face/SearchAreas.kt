package app.lipstick.tryon.face

/** A part of a picture to look for faces in, in pixels. */
data class Area(val left: Int, val top: Int, val width: Int, val height: Int) {
    fun isAllOf(pictureWidth: Int, pictureHeight: Int) = width == pictureWidth && height == pictureHeight

    /** Places the faces [found] in this area in the whole picture, without repeats and cut-off ones. */
    fun keep(found: List<Face>, pictureWidth: Int, pictureHeight: Int, already: List<Face> = emptyList()): List<Face> {
        val kept = already.toMutableList()
        for (face in found) {
            if (cuts(face, pictureWidth, pictureHeight)) continue
            val placed = toPicture(face, pictureWidth, pictureHeight)
            if (kept.none(placed::isSameAs)) kept += placed
        }
        return kept
    }

    /**
     * Whether [face], found in this area, runs off an edge that has more picture behind it. Its
     * points are guesses then, and a neighbouring area shows it whole.
     */
    private fun cuts(face: Face, pictureWidth: Int, pictureHeight: Int): Boolean {
        val (l, t, r, b) = face.outline
        return l < EDGE && left > 0 || t < EDGE && top > 0 ||
            r > 1 - EDGE && left + width < pictureWidth || b > 1 - EDGE && top + height < pictureHeight
    }

    /** Turns positions within this area into positions in the whole picture. */
    private fun toPicture(face: Face, pictureWidth: Int, pictureHeight: Int): Face {
        fun place(points: FloatArray) = FloatArray(points.size) { i ->
            if (i % 2 == 0) (left + points[i] * width) / pictureWidth else (top + points[i] * height) / pictureHeight
        }
        return Face(place(face.lips), place(face.outline))
    }

    private companion object {
        const val EDGE = 0.02f
    }
}

/**
 * The face finder shrinks whatever it is given, and misses faces narrower than 9 to 12% of that,
 * depending on the person.
 * Searching parts of the picture as well finds people who are further away.
 */
object SearchAreas {
    /** Below this many pixels a part has no faces left in it that are worth painting. */
    private const val SMALLEST = 320

    /** The whole picture, then halves, then quarters, each overlapping so no face is always cut. */
    fun ofPicture(width: Int, height: Int): List<Area> = buildList {
        add(Area(0, 0, width, height))
        for (share in listOf(2, 4)) {
            val side = maxOf(width, height) / share
            if (side < SMALLEST) break
            for (top in starts(height, side)) for (left in starts(width, side)) {
                add(Area(left, top, minOf(side, width), minOf(side, height)))
            }
        }
    }

    /** Twice the size of [face], or less at the edge of the picture. */
    fun around(face: Face, width: Int, height: Int): Area {
        val (l, t, r, b) = face.outline
        val reach = maxOf((r - l) * width, (b - t) * height)
        val left = (face.centerX * width - reach).toInt().coerceIn(0, width - 1)
        val top = (face.centerY * height - reach).toInt().coerceIn(0, height - 1)
        val right = (face.centerX * width + reach).toInt().coerceIn(left + 1, width)
        val bottom = (face.centerY * height + reach).toInt().coerceIn(top + 1, height)
        return Area(left, top, right - left, bottom - top)
    }

    /** Squares along the longer side of a camera frame. */
    fun ofFrame(width: Int, height: Int): List<Area> {
        val side = minOf(width, height)
        return if (width >= height) starts(width, side).map { Area(it, 0, side, side) }
        else starts(height, side).map { Area(0, it, side, side) }
    }

    /** Evenly spread starting points, at most half a part from each other. */
    private fun starts(length: Int, side: Int): List<Int> {
        if (length <= side) return listOf(0)
        val steps = (length - side + side / 2 - 1) / (side / 2)
        return (0..steps).map { it * (length - side) / steps }
    }
}

/**
 * Chooses where to look in each camera frame. There is only time for one search a frame, so while
 * nobody is found it takes turns between the whole frame and its parts, then stays where it works.
 */
class LiveSearch {
    private var turn = 0

    fun area(width: Int, height: Int): Area {
        if (turn % 2 == 0) return Area(0, 0, width, height)
        val parts = SearchAreas.ofFrame(width, height)
        return parts[turn / 2 % parts.size]
    }

    /** [faces] are those just found, placed in the whole frame. */
    fun report(faces: List<Face>, width: Int, height: Int) {
        if (faces.isEmpty()) {
            turn++
        } else if (faces.any { it.width(width, height) > NEAR * maxOf(width, height) }) {
            turn = 0 // close enough for the whole frame, which shows everybody
        }
    }

    private companion object {
        /** Well above the 12% that the finder may need, or it would go back and forth and lose the face each time. */
        const val NEAR = 0.15f
    }
}
