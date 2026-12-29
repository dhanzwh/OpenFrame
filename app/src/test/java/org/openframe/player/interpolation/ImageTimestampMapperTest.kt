package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageTimestampMapperTest {
    @Test
    fun refusesMappingUntilStableMatchedSamplesAreObserved() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 5,
            maximumOffsetDriftNs = 100_000L
        )
        val offsetNs = 3_250_000L

        repeat(4) { index ->
            val presentationTimeUs = 1_000_000L + index * 33_333L
            assertFalse(
                mapper.observeMatchedSample(
                    imageTimestampNs = presentationTimeUs * 1_000L + offsetNs,
                    presentationTimeUs = presentationTimeUs
                )
            )
            assertNull(mapper.toPresentationTimeUs(presentationTimeUs * 1_000L + offsetNs))
        }

        val finalPtsUs = 1_133_332L
        assertTrue(
            mapper.observeMatchedSample(
                imageTimestampNs = finalPtsUs * 1_000L + offsetNs,
                presentationTimeUs = finalPtsUs
            )
        )

        assertEquals(offsetNs, mapper.offsetNs)
        assertEquals(
            1_166_665L,
            mapper.toPresentationTimeUs(1_166_665L * 1_000L + offsetNs)
        )
    }

    @Test
    fun resetsCalibrationWhenProducerOffsetDrifts() {
        val mapper = ImageTimestampMapper(
            requiredStableSamples = 3,
            maximumOffsetDriftNs = 500_000L
        )

        repeat(3) { index ->
            val ptsUs = 100_000L + index * 10_000L
            mapper.observeMatchedSample(ptsUs * 1_000L + 1_000_000L, ptsUs)
        }
        assertTrue(mapper.isCalibrated)

        val driftedPtsUs = 140_000L
        assertFalse(
            mapper.observeMatchedSample(
                driftedPtsUs * 1_000L + 8_000_000L,
                driftedPtsUs
            )
        )
        assertEquals(1, mapper.calibrationSampleCount)
        assertNull(mapper.toPresentationTimeUs(150_000_000L))

        repeat(2) { index ->
            val ptsUs = 150_000L + index * 10_000L
            mapper.observeMatchedSample(ptsUs * 1_000L + 8_000_000L, ptsUs)
        }
        assertTrue(mapper.isCalibrated)
        assertEquals(200_000L, mapper.toPresentationTimeUs(208_000_000L))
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
            val ptsUs = 10_000L + index * 1_000L
            mapper.observeMatchedSample(ptsUs * 1_000L + 5_000_000L, ptsUs)
        }

        assertNull(mapper.toPresentationTimeUs(1_000_000L))
    }
}
