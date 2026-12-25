package app.lipstick.tryon.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameStatsTest {
    private val ms = 1_000_000L

    @Test
    fun `reports frame rate and percentiles`() {
        val stats = FrameStats(capacity = 100)
        // 100 frames, 40 ms apart, with tracking times from 1 to 100 ms.
        for (i in 1..100L) stats.record(i * 40 * ms, 2 * ms, i * ms, 3 * ms, hasFace = i <= 75)
        for (i in 1..50L) stats.recordCapture(i * 20 * ms, 40 * ms)
        val summary = stats.summary()!!
        assertEquals(50.0, summary.cameraFps, 1e-6)
        assertEquals(40.0, summary.exposureMs, 1e-6)
        assertEquals(25.0, summary.fps, 1e-6)
        assertEquals(50.0, summary.trackMs, 1e-6)
        assertEquals(55.0, summary.totalMs, 1e-6)
        assertEquals(100.0, summary.totalP95Ms, 1e-6)
        assertEquals(75.0, summary.facePercent, 1e-6)
    }

    @Test
    fun `only the newest frames count`() {
        val stats = FrameStats(capacity = 10)
        for (i in 1..10L) stats.record(i * ms, 0, 500 * ms, 0, true)
        for (i in 11..20L) stats.record(i * ms, 0, 5 * ms, 0, true)
        assertEquals(5.0, stats.summary()!!.totalP95Ms, 1e-6)
    }

    @Test
    fun `needs two frames, and forgets them on reset`() {
        val stats = FrameStats()
        stats.record(ms, 0, 0, 0, true)
        assertNull(stats.summary())
        stats.record(2 * ms, 0, 0, 0, true)
        stats.reset()
        assertNull(stats.summary())
    }
}
