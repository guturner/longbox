package com.guturner.longbox.e2e.journeys

import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import java.util.concurrent.ConcurrentLinkedQueue
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext

/**
 * Dispatchers.Main for a journey: one thread at a time, as on a device. Compose's test runner clicks from the test's
 * thread and draws on Swing's while the test's thread waits, so those two count as Main. What the server's answers set
 * off comes in on other threads: it waits here until the journey next waits for something ([runPending]). Run where it
 * came in, it would change the screen's state while the screen is being drawn, and now and then the change was lost.
 */
internal object JourneyMainDispatcher : MainCoroutineDispatcher() {
    private val pending = ConcurrentLinkedQueue<Runnable>()

    @Volatile
    private var journeyThread: Thread? = null

    override val immediate: MainCoroutineDispatcher get() = this

    /** Makes the calling thread the journey's. */
    fun start() {
        pending.clear()
        journeyThread = Thread.currentThread()
    }

    override fun isDispatchNeeded(context: CoroutineContext) = Thread.currentThread() != journeyThread && !SwingUtilities.isEventDispatchThread()

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        pending += block
    }

    /** Runs what's waiting for Main. Only the journey's own thread may; elsewhere this does nothing. */
    fun runPending() {
        if (Thread.currentThread() != journeyThread) return
        while (true) (pending.poll() ?: return).run()
    }
}
