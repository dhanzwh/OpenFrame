package org.openframe.player.interpolation

import android.graphics.ImageFormat
import android.graphics.Rect

/**
 * Converts an acquired Android YUV_420_888 image into the platform-neutral
 * metadata contract. Display dimensions, rotation and colour metadata must be
 * supplied from the matched Media3 Format or other observed source metadata.
 *
 * No pixel conversion or buffer copy is performed. The returned descriptor
 * describes the acquired image's planes; the caller must keep the
 * AcquiredImageFrame lease alive while any consumer reads those plane buffers.
 */
object Yuv420FrameDescriptorFactory {

    fun fromImage(
        frame: AcquiredImageFrame,
        presentationTimeUs: Long,
        displayWidth: Int,
        displayHeight: Int,
        rotationDegrees: Int = 0,
        colorInfo: FrameColorInfo = FrameColorInfo()
    ): FrameDescriptor {
        val image = frame.image
        require(image.format == ImageFormat.YUV_420_888) {
            "Expected YUV_420_888, got image format ${image.format}"
        }

        val cropRect = image.cropRect
        val crop = FrameCrop(
            left = cropRect.left,
            top = cropRect.top,
            right = cropRect.right,
            bottom = cropRect.bottom
        )
        val planes = image.planes.map { plane ->
            FramePlane(
                offsetBytes = plane.buffer.position().toLong(),
                rowStrideBytes = plane.rowStride,
                pixelStrideBytes = plane.pixelStride
            )
        }

        return create(
            presentationTimeUs = presentationTimeUs,
            codedWidth = image.width,
            codedHeight = image.height,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            rotationDegrees = rotationDegrees,
            crop = crop,
            planes = planes,
            colorInfo = colorInfo
        )
    }

    /**
     * Pure metadata constructor. Useful for validating observed ImageReader plane
     * metadata without constructing Android Image objects in local JVM unit tests.
     */
    fun create(
        presentationTimeUs: Long,
        codedWidth: Int,
        codedHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
        rotationDegrees: Int = 0,
        crop: FrameCrop,
        planes: List<FramePlane>,
        colorInfo: FrameColorInfo = FrameColorInfo()
    ): FrameDescriptor {
        require(planes.size == 3) {
            "YUV_420_888 requires exactly three planes, got ${planes.size}"
        }

        return FrameDescriptor(
            presentationTimeUs = presentationTimeUs,
            geometry = FrameGeometry(
                codedWidth = codedWidth,
                codedHeight = codedHeight,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                rotationDegrees = rotationDegrees,
                crop = crop
            ),
            pixelLayout = FramePixelLayout(
                format = FramePixelFormat.YUV_420_888,
                bitDepth = 8,
                chromaSubsampling = FrameChromaSubsampling.CS_420,
                planes = planes
            ),
            colorInfo = colorInfo
        )
    }
}
