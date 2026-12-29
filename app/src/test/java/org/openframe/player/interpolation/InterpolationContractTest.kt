package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InterpolationContractTest {
    private fun outputFrame(timestampUs: Long, id: Long): LeasedFrame {
        val lease = SharedFrameBufferLease.create(
            bufferId = id,
            ownership = FrameBufferOwnership.PIPELINE_OWNED
        ) {}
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
        return LeasedFrame(descriptor, lease)
    }

    @Test
    fun acceptsExactlyFactorMinusOneIntermediateFrames() {
        val output = InterpolationOutput(
            previousPresentationTimeUs = 0L,
            currentPresentationTimeUs = 40_000L,
            factor = 3,
            intermediateFrames = listOf(
                outputFrame(13_333L, 1L),
                outputFrame(26_666L, 2L)
            )
        )

        assertEquals(2, output.intermediateFrames.size)
    }

    @Test
    fun snapshotsInputListAndPreventsMutationAfterValidation() {
        val first = outputFrame(13_333L, 1L)
        val second = outputFrame(26_666L, 2L)
        val callerOwnedList = mutableListOf(first, second)
        val output = InterpolationOutput(0L, 40_000L, 3, callerOwnedList)

        callerOwnedList.clear()
        assertEquals(listOf(first, second), output.intermediateFrames)

        assertThrows(UnsupportedOperationException::class.java) {
            @Suppress("UNCHECKED_CAST")
            (output.intermediateFrames as MutableList<LeasedFrame>).clear()
        }
    }

    @Test
    fun preservesDataClassValueSemanticsWithDefensiveSnapshots() {
        val frames = listOf(outputFrame(13_333L, 1L), outputFrame(26_666L, 2L))
        val output = InterpolationOutput(0L, 40_000L, 3, frames)
        val copied = output.copy()

        assertEquals(output, copied)
        assertEquals(output.hashCode(), copied.hashCode())
        assertEquals(0L, output.component1())
        assertEquals(40_000L, output.component2())
        assertEquals(3, output.component3())
        assertEquals(frames, output.component4())
        assertEquals(
            "InterpolationOutput(previousPresentationTimeUs=0, currentPresentationTimeUs=40000, factor=3, intermediateFrames=$frames)",
            output.toString()
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncorrectIntermediateFrameCount() {
        InterpolationOutput(0L, 40_000L, 3, listOf(outputFrame(20_000L, 1L)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIntermediateTimestampOutsideSourceInterval() {
        InterpolationOutput(0L, 40_000L, 2, listOf(outputFrame(40_000L, 1L)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMonotonicButIncorrectCadence() {
        InterpolationOutput(
            0L, 40_000L, 3,
            listOf(outputFrame(13_000L, 1L), outputFrame(27_000L, 2L))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIntervalsTooShortToRepresentRequestedFactor() {
        InterpolationOutput(
            0L, 2L, 3,
            listOf(outputFrame(1L, 1L), outputFrame(2L, 2L))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonMonotonicIntermediateTimestamps() {
        InterpolationOutput(
            0L, 40_000L, 3,
            listOf(outputFrame(25_000L, 1L), outputFrame(20_000L, 2L))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedFactor() {
        InterpolationRequest(9)
    }

    @Test
    fun representsSupportedAndUnsupportedCapabilitiesExplicitly() {
        assertEquals(true, BackendCapability.SUPPORTED.supported)
        assertEquals(
            BackendBypassReason.UNSUPPORTED_PIXEL_FORMAT,
            BackendCapability.unsupported(BackendBypassReason.UNSUPPORTED_PIXEL_FORMAT).reason
        )
    }
}
