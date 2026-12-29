package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class YuvImageFrameIngressTest {
    private class RecordingLease(
        override val bufferId: Long,
        private val failOnRelease: Boolean = false
    ) : FrameBufferLease {
        override val ownership = FrameBufferOwnership.DECODER_BORROWED
        var releases = 0
            private set

        override fun release() {
            releases++
            if (failOnRelease) error("release failed for $bufferId")
        }
    }

    private fun leasedFrame(timestampUs: Long, id: Long, failOnRelease: Boolean = false): Pair<LeasedFrame, RecordingLease> {
        val lease = RecordingLease(id, failOnRelease)
        val descriptor = Yuv420FrameDescriptorFactory.create(
            presentationTimeUs = timestampUs,
            codedWidth = 640,
            codedHeight = 480,
            displayWidth = 640,
            displayHeight = 480,
            crop = FrameCrop(0, 0, 640, 480),
            planes = listOf(
                FramePlane(0L, 640, 1),
                FramePlane(1L, 320, 2),
                FramePlane(2L, 320, 2)
            )
        )
        return LeasedFrame(descriptor, lease) to lease
    }

    private fun ingress(queue: BoundedFrameQueue) = YuvImageFrameIngress(
        associations = ImageFrameTimestampAssociationQueue(
            capacity = 8,
            timestampMapper = ImageTimestampMapper(requiredStableSamples = 3)
        ),
        frameQueue = queue,
        metadataProvider = YuvImageFormatMetadataProvider { null }
    )

    @Test
    fun formatMetadataRejectsInvalidDimensionsAndRotation() {
        assertThrows(IllegalArgumentException::class.java) {
            YuvImageFormatMetadata(displayWidth = 0, displayHeight = 480)
        }
        assertThrows(IllegalArgumentException::class.java) {
            YuvImageFormatMetadata(displayWidth = 640, displayHeight = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            YuvImageFormatMetadata(
                displayWidth = 640,
                displayHeight = 480,
                rotationDegrees = 45
            )
        }
        assertEquals(
            90,
            YuvImageFormatMetadata(
                displayWidth = 640,
                displayHeight = 480,
                rotationDegrees = 90
            ).rotationDegrees
        )
    }

    @Test
    fun acceptedOfferTransfersLeaseToFrameQueue() {
        val queue = BoundedFrameQueue(capacity = 2)
        val ingress = ingress(queue)
        val (frame, lease) = leasedFrame(10L, 1L)

        val result = ingress.offerMatchedFrame(frame)

        assertTrue(result is YuvImageIngressResult.Enqueued)
        assertEquals(1, queue.size)
        assertEquals(0, lease.releases)
        assertEquals(frame, queue.poll())
        assertEquals(0, lease.releases)
    }

    @Test
    fun acceptedDropOldestReleasesOnlyTheEvictedLease() {
        val queue = BoundedFrameQueue(
            capacity = 1,
            overflowPolicy = FrameQueueOverflowPolicy.DROP_OLDEST
        )
        val ingress = ingress(queue)
        val (first, firstLease) = leasedFrame(10L, 1L)
        val (second, secondLease) = leasedFrame(20L, 2L)

        ingress.offerMatchedFrame(first)
        val result = ingress.offerMatchedFrame(second)

        assertTrue(result is YuvImageIngressResult.EnqueuedAfterDropping)
        assertEquals(1, firstLease.releases)
        assertEquals(0, secondLease.releases)
        assertEquals(second, queue.poll())
    }

    @Test
    fun rejectedFullOfferReleasesIncomingLease() {
        val queue = BoundedFrameQueue(
            capacity = 1,
            overflowPolicy = FrameQueueOverflowPolicy.REJECT_NEWEST
        )
        val ingress = ingress(queue)
        val (first, _) = leasedFrame(10L, 1L)
        val (second, secondLease) = leasedFrame(20L, 2L)

        ingress.offerMatchedFrame(first)
        val result = ingress.offerMatchedFrame(second)

        assertEquals(YuvImageIngressResult.RejectedFull, result)
        assertEquals(1, secondLease.releases)
        assertEquals(1, queue.size)
    }

    @Test
    fun rejectsAndReleasesFrameWhenQueueIsClosedOrTimestampRegresses() {
        val closedQueue = BoundedFrameQueue(capacity = 1)
        val closedIngress = ingress(closedQueue)
        closedQueue.close()
        val (closedFrame, closedLease) = leasedFrame(10L, 1L)

        assertEquals(
            YuvImageIngressResult.RejectedClosed,
            closedIngress.offerMatchedFrame(closedFrame)
        )
        assertEquals(1, closedLease.releases)

        val orderedQueue = BoundedFrameQueue(capacity = 2)
        val orderedIngress = ingress(orderedQueue)
        val (newer, _) = leasedFrame(20L, 2L)
        val (older, olderLease) = leasedFrame(10L, 3L)
        orderedIngress.offerMatchedFrame(newer)

        assertEquals(
            YuvImageIngressResult.RejectedNonMonotonic,
            orderedIngress.offerMatchedFrame(older)
        )
        assertEquals(1, olderLease.releases)
    }

    @Test
    fun evictionReleaseFailureKeepsNewFrameQueueOwned() {
        val queue = BoundedFrameQueue(
            capacity = 1,
            overflowPolicy = FrameQueueOverflowPolicy.DROP_OLDEST
        )
        val ingress = ingress(queue)
        val (first, firstLease) = leasedFrame(10L, 1L, failOnRelease = true)
        val (second, secondLease) = leasedFrame(20L, 2L)

        ingress.offerMatchedFrame(first)
        val result = ingress.offerMatchedFrame(second)

        assertTrue(result is YuvImageIngressResult.EnqueuedWithEvictionReleaseFailure)
        assertEquals(1, firstLease.releases)
        assertEquals(0, secondLease.releases)
        assertEquals(second, queue.poll())
    }

    @Test
    fun resetReleasesQueuedFramesAndAllowsLowerTimestampAgain() {
        val queue = BoundedFrameQueue(capacity = 2)
        val ingress = ingress(queue)
        val (old, oldLease) = leasedFrame(100L, 1L)
        ingress.offerMatchedFrame(old)

        ingress.reset()

        assertEquals(1, oldLease.releases)
        assertEquals(0, queue.size)
        val (new, newLease) = leasedFrame(10L, 2L)
        assertTrue(ingress.offerMatchedFrame(new) is YuvImageIngressResult.Enqueued)
        assertEquals(0, newLease.releases)
    }

    @Test
    fun reservationAndResetUseIngressSerializedEntryPoints() {
        val queue = BoundedFrameQueue(capacity = 2)
        val ingress = ingress(queue)

        assertEquals(
            ImageFrameReservationResult.Accepted,
            ingress.reserveForRenderedFrame(100L)
        )
        assertEquals(
            ImageFrameReservationResult.Accepted,
            ingress.reserveForRenderedFrame(200L)
        )

        ingress.reset()

        assertEquals(
            ImageFrameReservationResult.Accepted,
            ingress.reserveForRenderedFrame(10L)
        )
    }

    @Test
    fun helperDoesNotReleaseFrameWhenQueueAlreadyOwnsIt() {
        val queue = BoundedFrameQueue(capacity = 2)
        val ingress = ingress(queue)
        val (frame, lease) = leasedFrame(10L, 1L)

        ingress.offerMatchedFrame(frame)
        assertFalse(lease.releases > 0)
        queue.clear()
        assertEquals(1, lease.releases)
    }
}
