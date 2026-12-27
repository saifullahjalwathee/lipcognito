package app.lipstick.tryon.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/** Someone in the live view, remembered from one frame to the next. */
class Person {
    /** The newest [FaceMask.pixels], or null until first checked. The masking thread sets it. */
    @Volatile var mask: ByteArray? = null

    /** When the last check for hands and cups began. */
    var checkedAtNs = 0L

    val light = LipLight()
    private val lips = Steadier()
    private val outline = Steadier()
    internal var last: Face? = null

    internal fun steady(face: Face, width: Int, height: Int, atNs: Long): Face {
        val size = face.width(width, height)
        return Face(
            lips.update(face.lips, width / size, height / size, atNs),
            outline.update(face.outline, width / size, height / size, atNs),
        )
    }
}

/**
 * Works out who is who from frame to frame, since the tracker lists faces in any order. Someone who
 * is lost, even for one frame, comes back as a new person and is checked for hands afresh.
 */
class People {
    private var known = emptyList<Person>()

    /** The person behind each of [faces], in the same order. */
    fun follow(faces: List<Face>, width: Int, height: Int): List<Person> {
        class Match(val face: Int, val person: Person, val distance: Float)
        val matches = faces.flatMapIndexed { i, face ->
            known.map { person ->
                val last = person.last!!
                val moved = hypot((face.centerX - last.centerX) * width, (face.centerY - last.centerY) * height)
                Match(i, person, moved / face.width(width, height))
            }
        }.filter { it.distance < FURTHEST }.sortedBy { it.distance }
        val people = arrayOfNulls<Person>(faces.size)
        for (match in matches) {
            if (people[match.face] == null && match.person !in people) people[match.face] = match.person
        }
        known = faces.mapIndexed { i, face -> (people[i] ?: Person()).also { it.last = face } }
        return known
    }

    private companion object {
        /** How far a face can move between two frames, as a share of its width. */
        const val FURTHEST = 0.6f
    }
}

/**
 * Remembers whether several people are in view. Someone can be missed for a moment, for example while
 * turning away, so a group stays one until it has been small for about a second.
 */
class Company {
    var isGroup = false
        private set
    private var framesAlone = 0

    fun join() {
        isGroup = true
        framesAlone = 0
    }

    fun leave() {
        isGroup = false
    }

    /** Whether it is still a group after a frame with this many [faces]. */
    fun staysAfter(faces: Int): Boolean {
        framesAlone = if (faces > 1) 0 else framesAlone + 1
        return framesAlone < 30
    }
}

/**
 * Takes the shake out of points that are still, and lets go as they start to move, so they do not
 * trail behind. MediaPipe does this too, but only when it tracks a single face.
 *
 * This is the "1 euro filter" (Casiez, Roussel and Vogel, 2012) with the settings MediaPipe uses.
 */
class Steadier {
    private var raw = FloatArray(0)
    private var steady = FloatArray(0)
    private var speed = FloatArray(0)
    private var lastNs = 0L

    /** [points] are x, y pairs. [scaleX] and [scaleY] turn a step in them into a share of the face's width. */
    fun update(points: FloatArray, scaleX: Float, scaleY: Float, atNs: Long): FloatArray {
        val seconds = (atNs - lastNs) / 1e9f
        lastNs = atNs
        if (raw.size != points.size || seconds <= 0 || seconds > 1) {
            speed = FloatArray(points.size)
            steady = points.copyOf()
        } else {
            for (i in points.indices) {
                val now = (points[i] - raw[i]) * (if (i % 2 == 0) scaleX else scaleY) / seconds
                speed[i] += follow(SPEED_CUTOFF, seconds) * (now - speed[i])
                steady[i] += follow(CUTOFF + GIVE * abs(speed[i]), seconds) * (points[i] - steady[i])
            }
        }
        raw = points
        return steady.copyOf()
    }

    /** How much of a change to take over at once, from 0 to 1, for a cutoff in changes a second. */
    private fun follow(cutoff: Float, seconds: Float) = 1 / (1 + 1 / (2 * PI.toFloat() * cutoff * seconds))

    private companion object {
        const val CUTOFF = 0.05f
        const val GIVE = 80f
        const val SPEED_CUTOFF = 1f
    }
}
