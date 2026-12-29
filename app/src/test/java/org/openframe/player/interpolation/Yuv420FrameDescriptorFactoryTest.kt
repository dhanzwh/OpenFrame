package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Yuv420FrameDescriptorFactoryTest {
    private val planes = listOf(
        FramePlane(offsetBytes = 4L, rowStrideBytes = 2048, pixelStrideBytes = 1),
        FramePlane(offsetBytes = 16L, rowStrideBytes = 1024, pixelStrideBytes = 2),
        FramePlane(offsetBytes = 24L, rowStrideBytes = 1024, pixelStrideBytes = 2)
    )

    @Test
    fun createsYuvDescriptorFromObservedCropAndPlaneStrides() {
        val colors = FrameColorInfo(
            primaries = FrameColorPrimaries.BT2020,
            transfer = FrameColorTransfer.ST2084_PQ,
            matrix = FrameColorMatrix.BT2020_NCL,
            range = FrameColorRange.LIMITED
        )

        val descriptor = Yuv420FrameDescriptorFactory.create(
            presentationTimeUs = 1_234_567L,
            codedWidth = 1920,
            codedHeight = 1088,
            displayWidth = 1920,
            displayHeight = 1080,
            rotationDegrees = 90,
            crop = FrameCrop(0, 4, 1920, 1084),
            planes = planes,
            colorInfo = colors
        )

        assertEquals(1_234_567L, descriptor.presentationTimeUs)
        assertEquals(1920, descriptor.geometry.codedWidth)
        assertEquals(1088, descriptor.geometry.codedHeight)
        assertEquals(1920, descriptor.geometry.displayWidth)
        assertEquals(1080, descriptor.geometry.displayHeight)
        assertEquals(90, descriptor.geometry.rotationDegrees)
        assertEquals(FrameCrop(0, 4, 1920, 1084), descriptor.geometry.crop)
        assertEquals(FramePixelFormat.YUV_420_888, descriptor.pixelLayout.format)
        assertEquals(8, descriptor.pixelLayout.bitDepth)
        assertEquals(FrameChromaSubsampling.CS_420, descriptor.pixelLayout.chromaSubsampling)
        assertEquals(planes, descriptor.pixelLayout.planes)
        assertEquals(colors, descriptor.colorInfo)
    }

    @Test
    fun preservesUnspecifiedColorWhenNoColorMetadataWasObserved() {
        val descriptor = Yuv420FrameDescriptorFactory.create(
            presentationTimeUs = 0L,
            codedWidth = 640,
            codedHeight = 480,
            displayWidth = 640,
            displayHeight = 480,
            crop = FrameCrop(0, 0, 640, 480),
            planes = planes
        )

        assertEquals(FrameColorInfo(), descriptor.colorInfo)
    }

    @Test
    fun rejectsPlaneCollectionsThatAreNotThreePlaneYuv420() {
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420FrameDescriptorFactory.create(
                presentationTimeUs = 0L,
                codedWidth = 640,
                codedHeight = 480,
                displayWidth = 640,
                displayHeight = 480,
                crop = FrameCrop(0, 0, 640, 480),
                planes = planes.take(2)
            )
        }
    }

    @Test
    fun descriptorOwnsAnImmutableSnapshotOfObservedPlaneMetadata() {
        val mutablePlanes = planes.toMutableList()
        val descriptor = Yuv420FrameDescriptorFactory.create(
            presentationTimeUs = 0L,
            codedWidth = 640,
            codedHeight = 480,
            displayWidth = 640,
            displayHeight = 480,
            crop = FrameCrop(0, 0, 640, 480),
            planes = mutablePlanes
        )
        mutablePlanes.clear()

        assertEquals(3, descriptor.pixelLayout.planes.size)
        assertEquals(planes, descriptor.pixelLayout.planes)
    }
}
