package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Test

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
