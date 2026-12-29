package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class SharedFrameBufferLeaseTest {
    @Test
    fun finalReleaseRunsOnlyAfterEveryRetainedTokenIsReleased() {
        var releaseCount = 0
        val root = SharedFrameBufferLease.create(
            bufferId = 7L,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) { releaseCount++ }

        val retainedA = root.retain()
        val retainedB = retainedA.retain()

        root.release()
        root.release()
        assertEquals(0, releaseCount)

        retainedA.release()
        retainedA.release()
        assertEquals(0, releaseCount)

        retainedB.release()
        retainedB.release()
        assertEquals(1, releaseCount)
    }

    @Test
    fun concurrentTokenReleaseInvokesResourceCallbackExactlyOnce() {
        val releaseCount = AtomicInteger()
        val root = SharedFrameBufferLease.create(
            bufferId = 9L,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) { releaseCount.incrementAndGet() }
        val tokens = listOf(root, root.retain(), root.retain(), root.retain())
        val start = CountDownLatch(1)
        val threads = tokens.map { token ->
            Thread {
                start.await()
                token.release()
            }
        }

        threads.forEach { it.start() }
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(1, releaseCount.get())
        tokens.forEach { it.release() }
        assertEquals(1, releaseCount.get())
    }

    @Test(expected = IllegalStateException::class)
    fun cannotRetainAnAlreadyReleasedToken() {
        val root = SharedFrameBufferLease.create(
            bufferId = 8L,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) {}
        root.release()
        root.retain()
    }
}
