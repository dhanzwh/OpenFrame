package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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

        assertEquals(1, resourceA.releases)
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
    fun closedAssemblerRejectsWithoutTakingIncomingLease() {
        val assembler = AdjacentFramePairAssembler()
        assembler.close()
        val (frame, resource) = frame(10L, 1L)

        assertEquals(FramePairAssemblyResult.RejectedClosed, assembler.offer(frame))
        assertFalse(assembler.isOpenForTesting())
        assertEquals(0, resource.releases)
        frame.bufferLease.release()
    }

    private fun AdjacentFramePairAssembler.isOpenForTesting(): Boolean {
        val (probe, _) = frame(1L, 999L)
        return offer(probe) != FramePairAssemblyResult.RejectedClosed
    }
}
