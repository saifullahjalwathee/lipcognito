package app.lipstick.tryon.face

import android.util.Log
import com.google.mediapipe.tasks.core.Delegate
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Starts a model on the CPU, which is ready in a moment, and moves it to the GPU once that has
 * loaded. The GPU runs faster but takes seconds to load, and nobody should wait for that.
 *
 * [worker] is the one thread that uses the model. It also closes it, see [close].
 */
internal class QuickStart<T : AutoCloseable>(
    private val name: String,
    private val worker: ExecutorService,
    private val preferGpu: Boolean,
    private val load: (Delegate) -> T,
) {
    /** The model to use now, or null before anything has loaded. Only for the worker thread. */
    var model: T? = null
        private set

    /** What [model] runs on, or null before anything has loaded. */
    @Volatile var runsOn: Delegate? = null
        private set

    private var closed = false // used only on the worker thread

    /** Begins loading and returns at once. */
    fun start() {
        QuickLoads.begin()
        worker.execute {
            try {
                if (!closed) use(load(Delegate.CPU), Delegate.CPU)
            } finally {
                QuickLoads.end()
            }
        }
        if (!preferGpu) return
        thread(name = "$name loader") {
            QuickLoads.await()
            val onGpu = try {
                load(Delegate.GPU)
            } catch (e: RuntimeException) {
                Log.w(name, "The GPU is unavailable, staying on the CPU", e)
                return@thread
            }
            try {
                worker.execute { use(onGpu, Delegate.GPU) }
            } catch (_: RejectedExecutionException) {
                onGpu.close() // the app was closed in the meantime
            }
        }
    }

    private fun use(next: T, delegate: Delegate) {
        if (closed) return next.close()
        model?.close()
        model = next
        runsOn = delegate
        Log.i(name, "Running on $delegate")
    }

    /** Closes the model once the worker thread gets to it. */
    fun close() = worker.execute {
        closed = true
        model?.close()
        model = null
    }
}

/**
 * Lets every model get going on the CPU before any is loaded on the GPU. MediaPipe prepares one model
 * at a time in the whole app, so a quick one would otherwise wait seconds for a slow one.
 */
private object QuickLoads {
    private val lock = ReentrantLock()
    private val allDone = lock.newCondition()
    private var underWay = 0

    fun begin() = lock.withLock { underWay++ }

    fun end() = lock.withLock { if (--underWay == 0) allDone.signalAll() }

    fun await() = lock.withLock { while (underWay > 0) allDone.await() }
}
