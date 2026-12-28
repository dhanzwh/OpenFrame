package org.openframe.player.interpolation

/**
 * Platform-neutral description of one decoded video frame.
 *
 * This is metadata only: it deliberately contains no Android, MediaCodec, Surface,
 * Bitmap, or pixel-buffer object. A descriptor must be built from metadata that the
 * acquisition layer has actually observed, not from guessed defaults.
 */
data class FrameDescriptor(
    val presentationTimeUs: Long,
    val geometry: FrameGeometry,
    val pixelLayout: FramePixelLayout,
    val colorInfo: FrameColorInfo = FrameColorInfo()
) {
    init {
        require(presentationTimeUs >= 0L) { "presentationTimeUs must not be negative" }
    }

    val timebase: FrameTimestampTimebase
        get() = FrameTimestampTimebase.MICROSECONDS
}

enum class FrameTimestampTimebase {
    MICROSECONDS
}

data class FrameGeometry(
    val codedWidth: Int,
    val codedHeight: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val rotationDegrees: Int = 0,
    val crop: FrameCrop? = null
) {
    init {
        require(codedWidth > 0 && codedHeight > 0) { "Coded dimensions must be positive" }
        require(displayWidth > 0 && displayHeight > 0) { "Display dimensions must be positive" }
        require(rotationDegrees in setOf(0, 90, 180, 270)) {
            "rotationDegrees must be 0, 90, 180 or 270"
        }
        crop?.let {
            require(it.right <= codedWidth && it.bottom <= codedHeight) {
                "Crop rectangle must fit inside coded dimensions"
            }
        }
    }
}

/** Right and bottom are exclusive pixel coordinates. */
data class FrameCrop(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    init {
        require(left >= 0 && top >= 0) { "Crop origin must not be negative" }
        require(right > left && bottom > top) { "Crop rectangle must have positive area" }
    }
}

enum class FramePixelFormat(val expectedPlaneCount: Int?) {
    UNKNOWN(null),
    YUV_420_888(3),
    YV12(3),
    NV12(2),
    NV21(2),
    P010(2),
    RGBA_8888(1),
    RGBA_1010102(1)
}

enum class FrameChromaSubsampling {
    NOT_APPLICABLE,
    CS_420,
    CS_422,
    CS_444,
    UNKNOWN
}

/**
 * Describes storage layout, not the storage itself. Plane offsets are relative to
 * the beginning of the associated buffer; strides are measured in bytes.
 */
data class FramePixelLayout(
    val format: FramePixelFormat,
    val bitDepth: Int,
    val chromaSubsampling: FrameChromaSubsampling,
    val planes: List<FramePlane>
) {
    init {
        require(bitDepth in setOf(8, 10, 12, 16)) { "Unsupported bit depth: $bitDepth" }
        require(planes.isNotEmpty()) { "At least one plane is required" }
        format.expectedPlaneCount?.let { expected ->
            require(planes.size == expected) {
                "$format requires $expected planes, got ${planes.size}"
            }
        }
    }
}

data class FramePlane(
    val offsetBytes: Long,
    val rowStrideBytes: Int,
    val pixelStrideBytes: Int
) {
    init {
        require(offsetBytes >= 0L) { "offsetBytes must not be negative" }
        require(rowStrideBytes > 0) { "rowStrideBytes must be positive" }
        require(pixelStrideBytes > 0) { "pixelStrideBytes must be positive" }
    }
}

enum class FrameColorPrimaries {
    UNSPECIFIED,
    BT709,
    BT2020,
    DISPLAY_P3
}

enum class FrameColorTransfer {
    UNSPECIFIED,
    BT709,
    SRGB,
    ST2084_PQ,
    ARIB_B67_HLG
}

enum class FrameColorMatrix {
    UNSPECIFIED,
    BT709,
    BT601,
    BT2020_NCL
}

enum class FrameColorRange {
    UNSPECIFIED,
    LIMITED,
    FULL
}

data class FrameColorInfo(
    val primaries: FrameColorPrimaries = FrameColorPrimaries.UNSPECIFIED,
    val transfer: FrameColorTransfer = FrameColorTransfer.UNSPECIFIED,
    val matrix: FrameColorMatrix = FrameColorMatrix.UNSPECIFIED,
    val range: FrameColorRange = FrameColorRange.UNSPECIFIED,
    val hdrStaticMetadata: FrameHdrStaticMetadata? = null
)

/** Optional mastering/content-light values. Null means the source did not provide it. */
data class FrameHdrStaticMetadata(
    val maxContentLightLevel: Int? = null,
    val maxFrameAverageLightLevel: Int? = null,
    val masteringDisplayMaxLuminanceNits: Float? = null,
    val masteringDisplayMinLuminanceNits: Float? = null
) {
    init {
        require(maxContentLightLevel == null || maxContentLightLevel >= 0)
        require(maxFrameAverageLightLevel == null || maxFrameAverageLightLevel >= 0)
        require(masteringDisplayMaxLuminanceNits == null ||
            (masteringDisplayMaxLuminanceNits.isFinite() && masteringDisplayMaxLuminanceNits > 0f))
        require(masteringDisplayMinLuminanceNits == null ||
            (masteringDisplayMinLuminanceNits.isFinite() && masteringDisplayMinLuminanceNits >= 0f))
        if (masteringDisplayMaxLuminanceNits != null && masteringDisplayMinLuminanceNits != null) {
            require(masteringDisplayMaxLuminanceNits >= masteringDisplayMinLuminanceNits)
        }
    }
}

/**
 * A scoped claim on a frame buffer.
 *
 * DECODER_BORROWED: release ends this consumer's access; it must not release the
 * decoder's underlying buffer. PIPELINE_OWNED: release returns/frees the backing
 * resource owned by the pipeline. Implementations must make release idempotent.
 *
 * No implementation is wired to Media3 yet. The acquisition layer must define the
 * concrete synchronization and fence behavior before creating real leases.
 */
interface FrameBufferLease {
    val bufferId: Long
    val ownership: FrameBufferOwnership

    /** Ends this lease. Must be safe to call more than once. */
    fun release()
}

enum class FrameBufferOwnership {
    DECODER_BORROWED,
    PIPELINE_OWNED
}
