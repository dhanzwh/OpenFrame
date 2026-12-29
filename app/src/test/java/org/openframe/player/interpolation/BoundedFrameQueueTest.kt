package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedFrameQueueTest {
    private class TestLease(
        override val bufferId: Long,
        override val ownership: FrameBufferOwnership = FrameBufferOwnership.PIPELINE_OWNED,
        private val failOnRelease: Boolean = false
    ) : FrameBufferLease {
        var releaseCount = 0
            private set

        override fun release() {
            releaseCount += 1
            if (failOnRelease) error("release failed for $bufferId")
        }
    }

    private fun frame(
        timestampUs: Long,
        id: Long,
        failOnRelease: Boolean = false
    ): Pair<LeasedFrame, TestLease> {
        val lease = TestLease(id, failOnRelease = failOnRelease)
        val descriptor = FrameDescriptor(
            presentationTimeUs = timestampUs,
            geometry = FrameGeometry(16, 16, 16, 16),
            pixelLayout = FramePixelLayout(
                FramePixelFormat.RGBA_8888,
                8,
                FrameChromaSubsampling.NOT_APPLICABLE,
                listOf(FramePlane(0L, 64, 4))
            )
        )
        return LeasedFrame(descriptor, lease) to lease
    }

    @Test
    fun preservesFifoOrderAndTransfersLeaseOnPoll() {
        val queue = BoundedFrameQueue(capacity = 2)
        val (first, firstLease) = frame(10L, 1L)
        val (second, secondLease) = frame(20L, 2L)

        assertEquals(FrameQueueOfferResult.Accepted, queue.offer(first))
        assertEquals(FrameQueueOfferResult.Accepted, queue.offer(second))
        assertEquals(2, queue.size)
        assertEquals(first, queue.poll())
        assertEquals(second, queue.poll())
        assertEquals(0, firstLease.releaseCount)
        assertEquals(0, secondLease.releaseCount)
    }

    @Test
    fun dropOldestReleasesEvictedLeaseAndKeepsFreshFrames() {
        val queue = BoundedFrameQueue(2, FrameQueueOverflowPolicy.DROP_OLDEST)
        val (first, firstLease) = frame(10L, 1L)
        val (second, _) = frame(20L, 2L)
        val (third, _) = frame(30L, 3L)

        queue.offer(first)
        queue.offer(second)
        assertEquals(
            FrameQueueOfferResult.AcceptedAfterDropping(10L),
            queue.offer(third)
        )

        assertEquals(1, firstLease.releaseCount)
        assertEquals(20L, queue.poll()?.descriptor?.presentationTimeUs)
        assertEquals(30L, queue.poll()?.descriptor?.presentationTimeUs)
    }

    @Test
    fun reportsThatIncomingFrameWasAcceptedWhenEvictedLeaseReleaseThrows() {
        val queue = BoundedFrameQueue(1, FrameQueueOverflowPolicy.DROP_OLDEST)
        val (first, firstLease) = frame(10L, 1L, failOnRelease = true)
        val (second, secondLease) = frame(20L, 2L)

        queue.offer(first)
        val failure = try {
            queue.offer(second)
            error("Expected eviction release failure")
        } catch (error: FrameQueueEvictionReleaseException) {
            error
        }

        assertEquals(20L, failure.acceptedPresentationTimeUs)
        assertEquals(10L, failure.droppedPresentationTimeUs)
        assertEquals("release failed for 1", failure.cause?.message)
        assertEquals(1, firstLease.releaseCount)
        assertEquals(0, secondLease.releaseCount)
        assertEquals(second, queue.poll())
    }

    @Test
    fun rejectNewestLeavesIncomingLeaseWithCaller() {
        val queue = BoundedFrameQueue(1, FrameQueueOverflowPolicy.REJECT_NEWEST)
        val (first, _) = frame(10L, 1L)
        val (second, secondLease) = frame(20L, 2L)

        queue.offer(first)
        assertEquals(FrameQueueOfferResult.RejectedFull, queue.offer(second))
        assertEquals(0, secondLease.releaseCount)
        assertEquals(1, queue.size)
    }

    @Test
    fun reportsQueueOwnershipWhenEvictedLeaseThrowsAnError() {
        val queue = BoundedFrameQueue(1, FrameQueueOverflowPolicy.DROP_OLDEST)
        val (firstTemplate, _) = frame(10L, 1L)
        val (second, secondLease) = frame(20L, 2L)
        var firstReleaseAttempts = 0
        val firstLease = object : FrameBufferLease {
            override val bufferId = 1L
            override val ownership = FrameBufferOwnership.PIPELINE_OWNED
            override fun release() {
                firstReleaseAttempts++
                throw AssertionError("fatal release failure")
            }
        }
        val first = firstTemplate.copy(bufferLease = firstLease)
        queue.offer(first)

        val failure = try {
            queue.offer(second)
            error("Expected eviction release failure")
        } catch (error: FrameQueueEvictionReleaseException) {
            error
        }

        assertTrue(failure.cause is AssertionError)
        assertEquals(1, firstReleaseAttempts)
        assertEquals(0, secondLease.releaseCount)
        assertEquals(second, queue.poll())
    }

    @Test
    fun rejectsNonMonotonicTimestampsWithoutTakingLease() {
        val queue = BoundedFrameQueue(2)
        val (first, _) = frame(20L, 1L)
        val (older, olderLease) = frame(10L, 2L)

        queue.offer(first)
        assertEquals(FrameQueueOfferResult.RejectedNonMonotonic, queue.offer(older))
        assertEquals(0, olderLease.releaseCount)
    }

    @Test
    fun clearReleasesQueuedLeasesAndCanResetTimestamp() {
        val queue = BoundedFrameQueue(2)
        val (first, firstLease) = frame(10L, 1L)
        val (second, secondLease) = frame(20L, 2L)
        queue.offer(first)
        queue.offer(second)

        queue.clear()
        assertEquals(1, firstLease.releaseCount)
        assertEquals(1, secondLease.releaseCount)
        assertEquals(0, queue.size)

        val (discontinuous, _) = frame(5L, 3L)
        assertEquals(FrameQueueOfferResult.RejectedNonMonotonic, queue.offer(discontinuous))
        queue.clear(resetTimestamp = true)
        assertEquals(FrameQueueOfferResult.Accepted, queue.offer(discontinuous))
    }

    @Test
    fun clearAttemptsEveryReleaseAndPreservesLaterFailuresAsSuppressed() {
        val queue = BoundedFrameQueue(3)
        val (first, firstLease) = frame(10L, 1L, failOnRelease = true)
        val (second, secondLease) = frame(20L, 2L)
        val (third, thirdLease) = frame(30L, 3L, failOnRelease = true)
        queue.offer(first)
        queue.offer(second)
        queue.offer(third)

        val failure = try {
            queue.clear()
            error("Expected release failure")
        } catch (error: IllegalStateException) {
            error
        }

        assertEquals("release failed for 1", failure.message)
        assertEquals(1, failure.suppressed.size)
        assertEquals(1, firstLease.releaseCount)
        assertEquals(1, secondLease.releaseCount)
        assertEquals(1, thirdLease.releaseCount)
        assertEquals(0, queue.size)
    }

    @Test
    fun closeRemainsClosedAndAttemptsEveryReleaseWhenCallbackThrows() {
        val queue = BoundedFrameQueue(2)
        val (first, firstLease) = frame(10L, 1L, failOnRelease = true)
        val (second, secondLease) = frame(20L, 2L)
        queue.offer(first)
        queue.offer(second)

        try {
            queue.close()
            error("Expected release failure")
        } catch (error: IllegalStateException) {
            assertEquals("release failed for 1", error.message)
        }
        queue.close()

        assertTrue(queue.isClosed)
        assertEquals(1, firstLease.releaseCount)
        assertEquals(1, secondLease.releaseCount)
        assertNull(queue.poll())
    }

    @Test
    fun closeReleasesOwnedFramesAndRejectsFutureOffers() {
        val queue = BoundedFrameQueue(2)
        val (first, firstLease) = frame(10L, 1L)
        val (afterClose, afterCloseLease) = frame(20L, 2L)
        queue.offer(first)

        queue.close()
        queue.close()

        assertTrue(queue.isClosed)
        assertEquals(1, firstLease.releaseCount)
        assertEquals(FrameQueueOfferResult.RejectedClosed, queue.offer(afterClose))
        assertEquals(0, afterCloseLease.releaseCount)
        assertNull(queue.poll())
        assertFalse(queue.size > 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroCapacity() {
        BoundedFrameQueue(0)
    }
}
