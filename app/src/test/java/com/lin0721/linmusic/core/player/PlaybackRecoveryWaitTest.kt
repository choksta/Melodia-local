package com.lin0721.linmusic.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackRecoveryWaitTest {
    private val wait = PlaybackRecoveryWait()
    private val queue = ArrayDeque<() -> Unit>()
    private var calls = 0

    private fun validated() = wait.onValidated { queue.addLast(it) }

    @Test fun cancellationAfterValidationPreventsStalePlayback() {
        wait.await { calls++ }
        validated()
        wait.cancel()
        queue.removeFirst().invoke()
        assertEquals(0, calls)
    }

    @Test fun earlierEventCannotConsumeNewWaitEvenWithSameCallback() {
        val resume: () -> Unit = { calls++ }
        wait.await(resume)
        validated()
        wait.await(resume)
        queue.removeFirst().invoke()
        assertEquals(0, calls)
        validated()
        queue.removeFirst().invoke()
        assertEquals(1, calls)
    }

    @Test fun duplicateEventsCannotReplayOrConsumeWaitStartedByCallback() {
        wait.await {
            calls++
            wait.await { calls++ }
        }
        validated()
        validated()
        queue.removeFirst().invoke()
        queue.removeFirst().invoke()
        assertEquals(1, calls)
        validated()
        queue.removeFirst().invoke()
        assertEquals(2, calls)
    }
}
