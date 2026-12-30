package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageTimestampMapperTest {
    @Test
    fun mapsStableOneTimesClockRelationshipAfterMatchedSamples() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 5,
            maximumResidualNs = 100_000L
        )
        val offsetNs = 3_250_000L

        repeat(4) { index ->
            val ptsUs = 1_000_000L + index * 33_333L
            assertFalse(mapper.observeMatchedSample(ptsUs * 1_000L + offsetNs, ptsUs))
            assertNull(mapper.toPresentationTimeUs(ptsUs * 1_000L + offsetNs))
        }

        val finalPtsUs = 1_133_332L
        assertTrue(mapper.observeMatchedSample(finalPtsUs * 1_000L + offsetNs, finalPtsUs))
        assertEquals(1.0, mapper.clockScale!!, 0.000001)
        assertEquals(
            1_166_665L,
            mapper.toPresentationTimeUs(1_166_665L * 1_000L + offsetNs)
        )
    }

    @Test
    fun mapsStableTwoTimesPlaybackClockRelationship() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 5,
            maximumResidualNs = 100_000L
        )
        val imageStartNs = 1_000_000_000L
        val ptsStartNs = 2_500_000_000L

        repeat(5) { index ->
            val imageNs = imageStartNs + index * 33_333_000L
            val ptsUs = (ptsStartNs + index * 66_666_000L) / 1_000L
            mapper.observeMatchedSample(imageNs, ptsUs)
        }

        assertTrue(mapper.isCalibrated)
        assertEquals(2.0, mapper.clockScale!!, 0.000001)
        val futureImageNs = imageStartNs + 6L * 33_333_000L
        val expectedPtsUs = (ptsStartNs + 6L * 66_666_000L) / 1_000L
        assertEquals(expectedPtsUs, mapper.toPresentationTimeUs(futureImageNs))
    }

    @Test
    fun recalibratesWhenClockScaleChanges() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 4,
            maximumResidualNs = 100_000L
        )
        val imageStartNs = 1_000_000_000L

        repeat(4) { index ->
            val imageNs = imageStartNs + index * 40_000_000L
            val ptsUs = (imageNs + 2_000_000L) / 1_000L
            mapper.observeMatchedSample(imageNs, ptsUs)
        }
        assertTrue(mapper.isCalibrated)
        assertEquals(1.0, mapper.clockScale!!, 0.000001)

        var calibrated = false
        repeat(8) { index ->
            val imageNs = imageStartNs + (4L + index) * 40_000_000L
            val lastBeforeRateChangePtsNs = imageStartNs + 2_000_000L + 2L * 40_000_000L
            val firstAfterRateChangePtsNs = lastBeforeRateChangePtsNs + 80_000_000L
            val ptsNs = firstAfterRateChangePtsNs + index * 80_000_000L
            calibrated = mapper.observeMatchedSample(imageNs, ptsNs / 1_000L)
        }

        assertTrue(calibrated)
        assertEquals(2.0, mapper.clockScale!!, 0.000001)
    }

    @Test
    fun resetsWhenImageTimestampOrPresentationTimelineRegresses() {
        val mapper = ImageTimestampMapper(requiredStableSamples = 3)
        repeat(3) { index ->
            val ptsUs = 50_000L + index * 10_000L
            mapper.observeMatchedSample(ptsUs * 1_000L, ptsUs)
        }
        assertTrue(mapper.isCalibrated)

        assertFalse(mapper.observeMatchedSample(1_000_000L, 1_000L))
        assertEquals(1, mapper.calibrationSampleCount)
        assertNull(mapper.toPresentationTimeUs(1_000_000L))
    }

    @Test
    fun resetRequiresCalibrationAgain() {
        val mapper = ImageTimestampMapper(requiredStableSamples = 3)
        repeat(3) { index ->
            val ptsUs = 50_000L + index * 10_000L
            mapper.observeMatchedSample(ptsUs * 1_000L, ptsUs)
        }
        assertTrue(mapper.isCalibrated)

        mapper.reset()

        assertFalse(mapper.isCalibrated)
        assertEquals(0, mapper.calibrationSampleCount)
        assertNull(mapper.toPresentationTimeUs(100_000_000L))
    }

    @Test
    fun rejectsUnsafeTimestampInputs() {
        val mapper = ImageTimestampMapper()

        assertTrue(
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                mapper.observeMatchedSample(-1L, 0L)
            }.message!!.contains("Image timestamp")
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            mapper.observeMatchedSample(1L, Long.MAX_VALUE)
        }
    }

    @Test
    fun returnsNullWhenMappedTimeWouldBeNegative() {
        val mapper = ImageTimestampMapper(requiredStableSamples = 3)
        repeat(3) { index ->
            val imageNs = 10_000_000L + index * 1_000_000L
            val ptsUs = (imageNs - 5_000_000L) / 1_000L
            mapper.observeMatchedSample(imageNs, ptsUs)
        }

        assertNull(mapper.toPresentationTimeUs(1_000_000L))
    }
    @Test
    fun rejectsInvalidClockModelConfiguration() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ImageTimestampMapper(requiredStableSamples = 2)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ImageTimestampMapper(maximumResidualNs = -1L)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ImageTimestampMapper(minimumClockScale = 0.0)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ImageTimestampMapper(minimumClockScale = 2.0, maximumClockScale = 1.0)
        }
    }

    @Test
    fun refusesClockRelationshipsOutsideConfiguredScaleBounds() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 3,
            minimumClockScale = 0.5,
            maximumClockScale = 1.5
        )
        repeat(3) { index ->
            val imageNs = 1_000_000_000L + index * 10_000_000L
            val ptsUs = (2_000_000_000L + index * 20_000_000L) / 1_000L
            assertFalse(mapper.observeMatchedSample(imageNs, ptsUs))
        }
        assertFalse(mapper.isCalibrated)
        assertNull(mapper.toPresentationTimeUs(1_040_000_000L))
    }

}
