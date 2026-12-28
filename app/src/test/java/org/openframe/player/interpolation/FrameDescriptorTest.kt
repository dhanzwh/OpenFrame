package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Test

class FrameDescriptorTest {
    private fun validLayout() = FramePixelLayout(
        format = FramePixelFormat.YUV_420_888,
        bitDepth = 8,
        chromaSubsampling = FrameChromaSubsampling.CS_420,
        planes = listOf(
            FramePlane(0L, 1920, 1),
            FramePlane(2_073_600L, 960, 1),
            FramePlane(2_592_000L, 960, 1)
        )
    )

    @Test
    fun createsDescriptorWithExplicitMicrosecondTimebase() {
        val descriptor = FrameDescriptor(
            presentationTimeUs = 33_333L,
            geometry = FrameGeometry(1920, 1088, 1920, 1080, crop = FrameCrop(0, 0, 1920, 1080)),
            pixelLayout = validLayout()
        )

        assertEquals(FrameTimestampTimebase.MICROSECONDS, descriptor.timebase)
        assertEquals(33_333L, descriptor.presentationTimeUs)
        assertEquals(1920, descriptor.geometry.displayWidth)
        assertNull(descriptor.colorInfo.hdrStaticMetadata)
    }

    @Test
    fun snapshotsPlaneListAndPreventsMutationAfterValidation() {
        val sourcePlanes = mutableListOf(
            FramePlane(0L, 1920, 1),
            FramePlane(2_073_600L, 960, 1),
            FramePlane(2_592_000L, 960, 1)
        )
        val layout = FramePixelLayout(
            FramePixelFormat.YUV_420_888,
            8,
            FrameChromaSubsampling.CS_420,
            sourcePlanes
        )

        sourcePlanes.clear()

        assertEquals(3, layout.planes.size)
        assertThrows(UnsupportedOperationException::class.java) {
            (layout.planes as MutableList<FramePlane>).clear()
        }
    }

    @Test
    fun preservesValueSemanticsAndDefensiveCopyWhenCopied() {
        val original = validLayout()
        val equivalent = original.copy()
        val changed = original.copy(bitDepth = 10)

        assertEquals(original, equivalent)
        assertEquals(original.hashCode(), equivalent.hashCode())
        assertEquals(original.planes, equivalent.component4())
        assertEquals(10, changed.bitDepth)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativePresentationTimestamp() {
        FrameDescriptor(-1L, FrameGeometry(16, 16, 16, 16), validLayout())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCropOutsideCodedDimensions() {
        FrameGeometry(1920, 1080, 1920, 1080, crop = FrameCrop(0, 0, 1921, 1080))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidRotation() {
        FrameGeometry(1920, 1080, 1920, 1080, rotationDegrees = 45)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPlaneCountMismatch() {
        FramePixelLayout(
            FramePixelFormat.YUV_420_888,
            8,
            FrameChromaSubsampling.CS_420,
            listOf(FramePlane(0L, 16, 1))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidPlaneStride() {
        FramePlane(0L, 0, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInconsistentHdrLuminanceRange() {
        FrameHdrStaticMetadata(
            masteringDisplayMaxLuminanceNits = 100f,
            masteringDisplayMinLuminanceNits = 200f
        )
    }

    @Test
    fun preservesUnknownColorInformationInsteadOfGuessing() {
        assertEquals(FrameColorPrimaries.UNSPECIFIED, FrameColorInfo().primaries)
        assertEquals(FrameColorTransfer.UNSPECIFIED, FrameColorInfo().transfer)
        assertEquals(FrameColorRange.UNSPECIFIED, FrameColorInfo().range)
    }
}
