package app.lipstick.tryon.face

import com.google.mediapipe.tasks.core.Delegate
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class QuickStartTest {
    private class Model : AutoCloseable {
        override fun close() = Unit
    }

    /** One slow load on the GPU must not hold up another model that could already be running. */
    @Test
    fun everyModelStartsOnTheCpuBeforeAnyLoadsOnTheGpu() {
        val loads = Collections.synchronizedList(mutableListOf<Delegate>())
        val allLoaded = CountDownLatch(4)
        val workers = List(2) { Executors.newSingleThreadExecutor() }
        val models = workers.mapIndexed { i, worker ->
            QuickStart("Model $i", worker, preferGpu = true) { delegate ->
                if (delegate == Delegate.CPU) Thread.sleep(50L * (i + 1))
                loads += delegate
                Model().also { allLoaded.countDown() }
            }
        }
        models.forEach { it.start() }
        assertEquals(true, allLoaded.await(5, TimeUnit.SECONDS))
        assertEquals(listOf(Delegate.CPU, Delegate.CPU, Delegate.GPU, Delegate.GPU), loads)

        workers.forEach { it.shutdown() }
    }
}
