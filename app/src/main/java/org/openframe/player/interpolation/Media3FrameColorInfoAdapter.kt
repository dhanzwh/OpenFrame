package org.openframe.player.interpolation

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi

/**
 * Maps Media3's declared stream colorimetry into OpenFrame's platform-neutral metadata.
 *
 * Unknown Media3 values remain UNKNOWN rather than being guessed. CTA-861.3 static HDR
 * metadata is not decoded here; [FrameColorInfo.hasHdrStaticMetadata] records its presence
 * so downstream processing can avoid treating an HDR stream as fully described.
 */
@UnstableApi
object Media3FrameColorInfoAdapter {

    fun from(colorInfo: ColorInfo?): FrameColorInfo {
        if (colorInfo == null) return FrameColorInfo()

        return FrameColorInfo(
            primaries = when (colorInfo.colorSpace) {
                C.COLOR_SPACE_BT601 -> FrameColorPrimaries.BT601
                C.COLOR_SPACE_BT709 -> FrameColorPrimaries.BT709
                C.COLOR_SPACE_BT2020 -> FrameColorPrimaries.BT2020
                else -> FrameColorPrimaries.UNSPECIFIED
            },
            transfer = when (colorInfo.colorTransfer) {
                C.COLOR_TRANSFER_SDR -> FrameColorTransfer.BT709
                C.COLOR_TRANSFER_SRGB -> FrameColorTransfer.SRGB
                C.COLOR_TRANSFER_LINEAR -> FrameColorTransfer.LINEAR
                C.COLOR_TRANSFER_GAMMA_2_2 -> FrameColorTransfer.GAMMA_2_2
                C.COLOR_TRANSFER_ST2084 -> FrameColorTransfer.ST2084_PQ
                C.COLOR_TRANSFER_HLG -> FrameColorTransfer.ARIB_B67_HLG
                else -> FrameColorTransfer.UNSPECIFIED
            },
            matrix = when (colorInfo.colorSpace) {
                C.COLOR_SPACE_BT601 -> FrameColorMatrix.BT601
                C.COLOR_SPACE_BT709 -> FrameColorMatrix.BT709
                C.COLOR_SPACE_BT2020 -> FrameColorMatrix.BT2020_NCL
                else -> FrameColorMatrix.UNSPECIFIED
            },
            range = when (colorInfo.colorRange) {
                C.COLOR_RANGE_LIMITED -> FrameColorRange.LIMITED
                C.COLOR_RANGE_FULL -> FrameColorRange.FULL
                else -> FrameColorRange.UNSPECIFIED
            },
            hasHdrStaticMetadata = colorInfo.hdrStaticInfo != null
        )
    }
}
