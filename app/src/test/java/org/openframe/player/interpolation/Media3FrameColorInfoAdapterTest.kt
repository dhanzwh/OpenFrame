package org.openframe.player.interpolation

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class Media3FrameColorInfoAdapterTest {
    @Test
    fun mapsBt709LimitedSdrMetadata() {
        val source = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT709)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .setColorTransfer(C.COLOR_TRANSFER_SDR)
            .build()

        assertEquals(
            FrameColorInfo(
                primaries = FrameColorPrimaries.BT709,
                transfer = FrameColorTransfer.BT709,
                matrix = FrameColorMatrix.BT709,
                range = FrameColorRange.LIMITED
            ),
            Media3FrameColorInfoAdapter.from(source)
        )
    }

    @Test
    fun mapsBt2020PqAndFullRangeWithoutInventingStaticMetadata() {
        val source = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorRange(C.COLOR_RANGE_FULL)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084)
            .build()

        val result = Media3FrameColorInfoAdapter.from(source)

        assertEquals(FrameColorPrimaries.BT2020, result.primaries)
        assertEquals(FrameColorMatrix.BT2020_NCL, result.matrix)
        assertEquals(FrameColorTransfer.ST2084_PQ, result.transfer)
        assertEquals(FrameColorRange.FULL, result.range)
        assertFalse(result.hasHdrStaticMetadata)
    }

    @Test
    fun recordsPresenceOfHdrStaticMetadataWithoutPretendingToDecodeIt() {
        val source = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorTransfer(C.COLOR_TRANSFER_HLG)
            .setHdrStaticInfo(byteArrayOf(1, 2, 3))
            .build()

        val result = Media3FrameColorInfoAdapter.from(source)

        assertEquals(FrameColorTransfer.ARIB_B67_HLG, result.transfer)
        assertTrue(result.hasHdrStaticMetadata)
        assertEquals(null, result.hdrStaticMetadata)
    }

    @Test
    fun keepsUnknownValuesUnspecifiedAndHandlesNullColorInfo() {
        val unknown = ColorInfo.Builder().build()
        assertEquals(FrameColorInfo(), Media3FrameColorInfoAdapter.from(unknown))
        assertEquals(FrameColorInfo(), Media3FrameColorInfoAdapter.from(null))
    }

    @Test
    fun mapsLinearAndGamma22TransferCharacteristics() {
        val linear = ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_LINEAR).build()
        val gamma = ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_GAMMA_2_2).build()

        assertEquals(FrameColorTransfer.LINEAR, Media3FrameColorInfoAdapter.from(linear).transfer)
        assertEquals(FrameColorTransfer.GAMMA_2_2, Media3FrameColorInfoAdapter.from(gamma).transfer)
    }

    @Test
    fun mapsBt601Colorimetry() {
        val source = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT601)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .setColorTransfer(C.COLOR_TRANSFER_SDR)
            .build()

        val result = Media3FrameColorInfoAdapter.from(source)

        assertEquals(FrameColorPrimaries.BT601, result.primaries)
        assertEquals(FrameColorMatrix.BT601, result.matrix)
    }
}
