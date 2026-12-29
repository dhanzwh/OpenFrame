package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class AdjacentFramePairAssemblerTest {
    private class ResourceCounter {
        var releases = 0
    }

    private fun frame(timestampUs: Long, id: Long): Pair<LeasedFrame, ResourceCounter> {
        val resource = ResourceCounter()
        val lease = SharedFrameBufferLease.create(
            bufferId = id,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) { resource.releases++ }
        val descriptor = FrameDescriptor(
            presentationTimeUs = timestampUs,
            geometry = FrameGeometry(32, 32, 32, 32),
            pixelLayout = FramePixelLayout(
                FramePixelFormat.RGBA_8888,
                8,
                FrameChromaSubsampling.NOT_APPLICABLE,
                listOf(FramePlane(0L, 128, 4))
            )
        )
        return LeasedFrame(descriptor, lease) to resource
    }

    @Test
    fun createsOverlappingPairsWithoutPrematurelyReleasingSharedMiddleFrame() {
        val assembler = AdjacentFramePairAssembler()
        val (a, resourceA) = frame(10L, 1L)
        val (b, resourceB) = frame(20L, 2L)
        val (c, resourceC) = frame(30L, 3L)

        assertEquals(FramePairAssemblyResult.BufferedFirstFrame, assembler.offer(a))
        val pairAB = (assembler.offer(b) as FramePairAssemblyResult.PairReady).pair
        val pairBC = (assembler.offer(c) as FramePairAssemblyResult.PairReady).pair

        assertEquals(0, resourceA.releases)
        assertEquals(0, resourceB.releases)
        assertEquals(0, resourceC.releases)
        assertEquals(10L, pairAB.previous.presentationTimeUs)
        assertEquals(20L, pairAB.current.presentationTimeUs)
        assertEquals(20L, pairBC.previous.presentationTimeUs)
        assertEquals(30L, pairBC.current.presentationTimeUs)

        pairAB.close()
        assertEquals(1, resourceA.releases)
        assertEquals(0, resourceB.releases)

        pairBC.close()
        assertEquals(1, resourceB.releases)
        assertEquals(0, resourceC.releases)

        assembler.close()
        assertEquals(1, resourceC.releases)
    }

    @Test
    fun rejectsNonMonotonicFrameWithoutTakingItsLease() {
        val assembler = AdjacentFramePairAssembler()
        val (first, _) = frame(20L, 1L)
        val (older, olderResource) = frame(10L, 2L)

        assertEquals(FramePairAssemblyResult.BufferedFirstFrame, assembler.offer(first))
        assertEquals(
            FramePairAssemblyResult.RejectedNonMonotonic,
            assembler.offer(older)
        )
        assertEquals(0, olderResource.releases)

        older.bufferLease.release()
        assembler.close()
    }

    @Test
    fun resetReleasesHeldFrameAndAllowsNewTimestampSequence() {
        val assembler = AdjacentFramePairAssembler()
        val (first, firstResource) = frame(100L, 1L)
        val (afterSeek, _) = frame(5L, 2L)

        assembler.offer(first)
        assembler.reset()
        assertEquals(1, firstResource.releases)
        assertEquals(FramePairAssemblyResult.BufferedFirstFrame, assembler.offer(afterSeek))
        assembler.close()
    }

    @Test
    fun pairCloseIsIdempotent() {
        val assembler = AdjacentFramePairAssembler()
        val (first, firstResource) = frame(10L, 1L)
        val (second, secondResource) = frame(20L, 2L)

        assembler.offer(first)
        val pair = (assembler.offer(second) as FramePairAssemblyResult.PairReady).pair
        pair.close()
        pair.close()

        assertEquals(1, firstResource.releases)
        assertEquals(0, secondResource.releases)
        assembler.close()
        assertEquals(1, secondResource.releases)
    }

    @Test
    fun concurrentPairCloseReleasesEachLeaseExactlyOnce() {
        val (previousFrame, previousResource) = frame(10L, 1L)
        val (currentFrame, currentResource) = frame(20L, 2L)
        val pair = FramePair(
            previousFrame.descriptor,
            currentFrame.descriptor,
            previousFrame.bufferLease as RetainableFrameBufferLease,
            currentFrame.bufferLease as RetainableFrameBufferLease
        )
        val start = CountDownLatch(1)
        val completed = AtomicInteger()
        val threads = List(8) {
            Thread {
                start.await()
                pair.close()
                completed.incrementAndGet()
            }
        }

        threads.forEach { it.start() }
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(8, completed.get())
        assertEquals(1, previousResource.releases)
        assertEquals(1, currentResource.releases)
        assertThrows(IllegalStateException::class.java) {
            pair.previousBufferLease
        }
    }

    @Test
    fun pairCloseReleasesSecondLeaseWhenFirstReleaseThrows() {
        val previousLease = SharedFrameBufferLease.create(
            bufferId = 10L,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) {
            throw IllegalStateException("synthetic release failure")
        }
        var currentReleased = 0
        val currentLease = SharedFrameBufferLease.create(
            bufferId = 20L,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) {
            currentReleased++
        }
        fun descriptor(timestampUs: Long) = FrameDescriptor(
            presentationTimeUs = timestampUs,
            geometry = FrameGeometry(32, 32, 32, 32),
            pixelLayout = FramePixelLayout(
                FramePixelFormat.RGBA_8888,
                8,
                FrameChromaSubsampling.NOT_APPLICABLE,
                listOf(FramePlane(0L, 128, 4))
            )
        )
        val previousDescriptor = descriptor(10L)
        val currentDescriptor = descriptor(20L)
        val pair = FramePair(
            previousDescriptor,
            currentDescriptor,
            previousLease,
            currentLease
        )

        try {
            pair.close()
            throw AssertionError("Expected previous lease release to fail")
        } catch (expected: IllegalStateException) {
            assertEquals("synthetic release failure", expected.message)
        }

        assertEquals(1, currentReleased)
        pair.close()
        assertEquals(1, currentReleased)
    }

    @Test
    fun resetClearsHeldFrameEvenWhenLeaseReleaseThrows() {
        val assembler = AdjacentFramePairAssembler()
        val failingLease = SharedFrameBufferLease.create(
            bufferId = 100L,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) {
            throw IllegalStateException("synthetic reset failure")
        }
        val descriptor = FrameDescriptor(
            presentationTimeUs = 100L,
            geometry = FrameGeometry(32, 32, 32, 32),
            pixelLayout = FramePixelLayout(
                FramePixelFormat.RGBA_8888,
                8,
                FrameChromaSubsampling.NOT_APPLICABLE,
                listOf(FramePlane(0L, 128, 4))
            )
        )
        assertEquals(
            FramePairAssemblyResult.BufferedFirstFrame,
            assembler.offer(LeasedFrame(descriptor, failingLease))
        )

        try {
            assembler.reset()
            throw AssertionError("Expected held lease release to fail")
        } catch (expected: IllegalStateException) {
            assertEquals("synthetic reset failure", expected.message)
        }

        val (afterReset, _) = frame(5L, 101L)
        assertEquals(
            FramePairAssemblyResult.BufferedFirstFrame,
            assembler.offer(afterReset)
        )
        assembler.close()
    }

    @Test
    fun closedAssemblerRejectsWithoutTakingIncomingLease() {
        val assembler = AdjacentFramePairAssembler()
        assembler.close()
        val (incoming, resource) = frame(10L, 1L)

        assertEquals(FramePairAssemblyResult.RejectedClosed, assembler.offer(incoming))
        assertEquals(0, resource.releases)
        incoming.bufferLease.release()
        assertEquals(1, resource.releases)
    }
}
