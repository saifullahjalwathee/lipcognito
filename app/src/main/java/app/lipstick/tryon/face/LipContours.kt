package app.lipstick.tryon.face

/**
 * Face-mesh point numbers for the lip edges, in order around the mouth.
 *
 * Both loops start at the same mouth corner and run the same way, so `OUTER[i]` and `INNER[i]` sit
 * opposite each other. Filling between them colours the lips and leaves teeth and tongue alone.
 */
object LipContours {
    val OUTER = intArrayOf(
        61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185,
    )
    val INNER = intArrayOf(
        78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308, 415, 310, 311, 312, 13, 82, 81, 80, 191,
    )

    /** Points in each loop. */
    val SIZE = OUTER.size

    /** Every point the app needs from the tracker: the outer loop, then the inner loop. */
    val ALL = OUTER + INNER
}
