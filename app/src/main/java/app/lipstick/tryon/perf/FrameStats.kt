package app.lipstick.tryon.perf

import java.util.Locale

/** Rolling timings for the most recent frames. [openedAtNs] is when the app was started. */
class FrameStats(private val capacity: Int = 150, private val openedAtNs: Long = 0) {
    private class Sample(
        val atNs: Long,
        val copyNs: Long,
        val trackNs: Long,
        val drawNs: Long,
        val hasFace: Boolean,
        val visibleLips: Float,
    ) {
        val totalNs get() = copyNs + trackNs + drawNs
    }

    data class Summary(
        val fps: Double,
        val copyMs: Double,
        val trackMs: Double,
        val drawMs: Double,
        val totalMs: Double,
        val totalP95Ms: Double,
        /** Share of frames with a face. Tracking is cheaper without one, so low values mislead. */
        val facePercent: Double,
        /** What the camera delivered. If this matches [fps], the camera sets the pace, not the app. */
        val cameraFps: Double,
        /** Longer than 33 ms means the light is too low for 30 frames a second. */
        val exposureMs: Double,
        /** Time to look for things covering the face. Runs alongside, so it is not part of the total. */
        val maskMs: Double,
        /** How much of the lips was visible, on average. */
        val lipsPercent: Double,
        /** From opening the app to the first camera picture and to the first lipstick, or 0 before that. */
        val pictureAfterMs: Double,
        val lipstickAfterMs: Double,
    ) {
        override fun toString(): String = String.format(
            Locale.ROOT,
            "fps=%.1f copy=%.1f track=%.1f draw=%.1f total=%.1f p95=%.1f face=%.0f camera=%.1f exposure=%.1f mask=%.1f lips=%.0f opened=%.0f painted=%.0f",
            fps, copyMs, trackMs, drawMs, totalMs, totalP95Ms, facePercent, cameraFps, exposureMs, maskMs, lipsPercent,
            pictureAfterMs, lipstickAfterMs,
        )
    }

    private val samples = ArrayDeque<Sample>()
    private val captures = ArrayDeque<Long>()
    private var exposureNs = 0L
    private var maskNs = 0L
    private var pictureAfterNs = 0L
    private var lipstickAfterNs = 0L

    /** Records one drawn frame. [atNs] is when drawing finished. */
    @Synchronized
    fun record(atNs: Long, copyNs: Long, trackNs: Long, drawNs: Long, hasFace: Boolean, visibleLips: Float = 1f) {
        if (pictureAfterNs == 0L) pictureAfterNs = atNs - openedAtNs
        if (lipstickAfterNs == 0L && visibleLips > 0 && hasFace) lipstickAfterNs = atNs - openedAtNs
        if (samples.size == capacity) samples.removeFirst()
        samples.addLast(Sample(atNs, copyNs, trackNs, drawNs, hasFace, visibleLips))
    }

    /** Records one frame taken by the camera, whether or not the app gets to draw it. */
    @Synchronized
    fun recordCapture(atNs: Long, exposureNs: Long) {
        if (captures.size == capacity) captures.removeFirst()
        captures.addLast(atNs)
        this.exposureNs = exposureNs
    }

    @Synchronized
    fun recordMask(ns: Long) {
        maskNs = ns
    }

    /** Forgets old frames, so time spent in the background does not count as slowness. */
    @Synchronized
    fun reset() {
        samples.clear()
        captures.clear()
    }

    /** Typical (median) stage times and the 95th percentile total, or null without enough frames. */
    @Synchronized
    fun summary(): Summary? {
        if (samples.size < 2) return null
        val spanNs = samples.last().atNs - samples.first().atNs
        if (spanNs <= 0) return null
        return Summary(
            fps = perSecond(samples.size, spanNs),
            copyMs = percentileMs(50) { it.copyNs },
            trackMs = percentileMs(50) { it.trackNs },
            drawMs = percentileMs(50) { it.drawNs },
            totalMs = percentileMs(50) { it.totalNs },
            totalP95Ms = percentileMs(95) { it.totalNs },
            facePercent = 100.0 * samples.count { it.hasFace } / samples.size,
            cameraFps = if (captures.size < 2) 0.0 else perSecond(captures.size, captures.last() - captures.first()),
            exposureMs = exposureNs / 1e6,
            maskMs = maskNs / 1e6,
            lipsPercent = 100.0 * samples.map { it.visibleLips }.average(),
            pictureAfterMs = pictureAfterNs / 1e6,
            lipstickAfterMs = lipstickAfterNs / 1e6,
        )
    }

    private fun perSecond(count: Int, spanNs: Long) = (count - 1) * 1e9 / spanNs

    /** Nearest-rank percentile. */
    private fun percentileMs(percent: Int, value: (Sample) -> Long): Double {
        val sorted = samples.map(value).sorted()
        val rank = (percent * sorted.size + 99) / 100
        return sorted[rank - 1] / 1e6
    }
}
