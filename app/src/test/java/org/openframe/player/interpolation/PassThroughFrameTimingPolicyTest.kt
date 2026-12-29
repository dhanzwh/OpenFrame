package org.openframe.player.interpolation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassThroughFrameTimingPolicyTest {
    @Test
    fun forcesReleaseOnlyForVeryLateFramesAfterAReleaseGap() {
        assertTrue(PassThroughFrameTimingPolicy.shouldForceRelease(-30_001L, 100_001L))
        assertFalse(PassThroughFrameTimingPolicy.shouldForceRelease(-30_001L, 100_000L))
        assertFalse(PassThroughFrameTimingPolicy.shouldForceRelease(-30_000L, 200_000L))
        assertFalse(PassThroughFrameTimingPolicy.shouldForceRelease(0L, 200_000L))
    }

    @Test
    fun dropsLateFramesButPreservesTheLastFrame() {
        assertTrue(PassThroughFrameTimingPolicy.shouldDrop(-30_001L, false))
        assertFalse(PassThroughFrameTimingPolicy.shouldDrop(-30_000L, false))
        assertFalse(PassThroughFrameTimingPolicy.shouldDrop(-100_000L, true))
        assertFalse(PassThroughFrameTimingPolicy.shouldDrop(0L, false))
    }
}
