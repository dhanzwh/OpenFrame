package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageFrameTimestampAssociationQueueTest {
    @Test
    fun associatesImagesWithRenderedFramesInFifoOrder() {
        val mapper = ImageTimestampMapper(requiredStableSamples = 3)
        val queue = ImageFrameTimestampAssociationQueue(capacity = 3, timestampMapper = mapper)

        assertEquals(
            ImageFrameReservationResult.Accepted,
            queue.reserveForRenderedFrame(100_000L)
        )
        assertEquals(
            ImageFrameReservationResult.Accepted,
            queue.reserveForRenderedFrame(133_333L)
        )
        assertEquals(
            ImageFrameReservationResult.Accepted,
            queue.reserveForRenderedFrame(166_666L)
        )

        val first = queue.associateImage(1_100_000_000L) as ImageFrameAssociationResult.Matched
        val second = queue.associateImage(1_133_333_000L) as ImageFrameAssociationResult.Matched
        val third = queue.associateImage(1_166_666_000L) as ImageFrameAssociationResult.Matched

        assertEquals(100_000L, first.presentationTimeUs)
        assertEquals(133_333L, second.presentationTimeUs)
        assertEquals(166_666L, third.presentationTimeUs)
        assertFalse(first.isCalibrated)
        assertFalse(second.isCalibrated)
        assertTrue(third.isCalibrated)
        assertEquals(166_666L, third.mappedPresentationTimeUs)
        assertEquals(0, queue.size)
    }

    @Test
    fun unmatchedImagesDoNotContaminateClockCalibration() {
        val mapper = ImageTimestampMapper(requiredStableSamples = 3)
        val queue = ImageFrameTimestampAssociationQueue(capacity = 3, timestampMapper = mapper)

        assertEquals(
            ImageFrameAssociationResult.UnmatchedImage,
            queue.associateImage(1_000_000L)
        )
        assertEquals(0, mapper.calibrationSampleCount)

        queue.reserveForRenderedFrame(10_000L)
        val matched = queue.associateImage(10_000_000L) as ImageFrameAssociationResult.Matched
        assertEquals(10_000L, matched.presentationTimeUs)
        assertEquals(1, mapper.calibrationSampleCount)
    }

    @Test
    fun rejectsCapacityOverflowAndTimestampRegression() {
        val queue = ImageFrameTimestampAssociationQueue(
            capacity = 2,
            timestampMapper = ImageTimestampMapper()
        )

        queue.reserveForRenderedFrame(100L)
        queue.reserveForRenderedFrame(200L)

        assertEquals(
            ImageFrameReservationResult.RejectedFull,
            queue.reserveForRenderedFrame(300L)
        )
        assertEquals(
            ImageFrameAssociationResult.Matched::class.java,
            queue.associateImage(1_000_000L)::class.java
        )
        assertEquals(
            ImageFrameReservationResult.RejectedNonMonotonic,
            queue.reserveForRenderedFrame(150L)
        )
        assertEquals(1, queue.size)
    }

    @Test
    fun resetClearsPendingAssociationsAndRequiresFreshCalibration() {
        val mapper = ImageTimestampMapper(requiredStableSamples = 3)
        val queue = ImageFrameTimestampAssociationQueue(capacity = 3, timestampMapper = mapper)

        repeat(3) { index ->
            val ptsUs = 10_000L + index * 1_000L
            queue.reserveForRenderedFrame(ptsUs)
            queue.associateImage(ptsUs * 1_000L + 500_000L)
        }
        assertTrue(queue.isCalibrated)

        queue.reserveForRenderedFrame(20_000L)
        queue.reset()

        assertEquals(0, queue.size)
        assertFalse(queue.isCalibrated)
        assertEquals(ImageFrameAssociationResult.UnmatchedImage, queue.associateImage(99_000_000L))
        assertNull(mapper.toPresentationTimeUs(99_000_000L))
    }

    @Test
    fun reportsWhenAPreviouslyCalibratedClockRelationshipChanges() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 3,
            maximumResidualNs = 100_000L
        )
        val queue = ImageFrameTimestampAssociationQueue(capacity = 8, timestampMapper = mapper)

        repeat(3) { index ->
            val imageNs = 1_000_000_000L + index * 40_000_000L
            val ptsUs = (imageNs + 2_000_000L) / 1_000L
            queue.reserveForRenderedFrame(ptsUs)
            queue.associateImage(imageNs)
        }
        assertTrue(queue.isCalibrated)

        val imageNs = 1_120_000_000L + 40_000_000L
        val ptsUs = (1_000_000_000L + 2_000_000L + 3L * 80_000_000L) / 1_000L
        queue.reserveForRenderedFrame(ptsUs)
        val result = queue.associateImage(imageNs) as ImageFrameAssociationResult.Matched

        assertTrue(result.calibrationWasReset)
        assertFalse(result.isCalibrated)
        assertNull(result.mappedPresentationTimeUs)
    }
}
