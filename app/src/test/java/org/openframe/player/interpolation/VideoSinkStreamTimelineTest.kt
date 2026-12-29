package org.openframe.player.interpolation

import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class VideoSinkStreamTimelineTest {
    @Test
    fun streamAndFormatChangesApplyOnlyToFramesAfterTheirBoundary() {
        val timeline = VideoSinkStreamTimeline()

        timeline.setStreamTimestampInfo(100L)
        timeline.onInputStreamChanged(1920, 1080)
        val first = timeline.updateForFrame(0L)

        assertTrue(first.streamStartChanged)
        assertEquals(100L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(1920, 1080), first.videoSize)

        timeline.onFrameAccepted(10L)
        timeline.setStreamTimestampInfo(500L)
        timeline.onInputStreamChanged(1280, 720)

        val previousStreamFrame = timeline.updateForFrame(10L)
        assertFalse(previousStreamFrame.streamStartChanged)
        assertNull(previousStreamFrame.videoSize)
        assertEquals(100L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(1920, 1080), timeline.outputVideoSize)

        val newStreamFrame = timeline.updateForFrame(11L)
        assertTrue(newStreamFrame.streamStartChanged)
        assertEquals(500L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(1280, 720), newStreamFrame.videoSize)
    }

    @Test
    fun flushRetainsLatestPendingEventsForASeekToLowerTimestamp() {
        val timeline = VideoSinkStreamTimeline()
        timeline.setStreamTimestampInfo(100L)
        timeline.onInputStreamChanged(1920, 1080)
        timeline.updateForFrame(0L)

        timeline.onFrameAccepted(500L)
        timeline.setStreamTimestampInfo(900L)
        timeline.onInputStreamChanged(640, 480)
        timeline.flush()

        val afterSeek = timeline.updateForFrame(0L)
        assertTrue(afterSeek.streamStartChanged)
        assertEquals(900L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(640, 480), afterSeek.videoSize)
        assertNull(timeline.latestInputPresentationTimeUs)
    }

    @Test
    fun rendererDisableResetsVideoSizeForTheNextEnableCycle() {
        val timeline = VideoSinkStreamTimeline()
        timeline.onInputStreamChanged(1920, 1080)
        assertEquals(VideoSize(1920, 1080), timeline.updateForFrame(0L).videoSize)

        timeline.onFrameAccepted(100L)
        timeline.onRendererDisabled()
        timeline.onInputStreamChanged(1920, 1080)

        val firstFrameAfterReenable = timeline.updateForFrame(0L)
        assertEquals(VideoSize(1920, 1080), firstFrameAfterReenable.videoSize)
    }

    @Test
    fun formatChangesAreCoalescedAtTheNextFrameBoundary() {
        val timeline = VideoSinkStreamTimeline()
        timeline.onFrameAccepted(20L)
        timeline.onInputStreamChanged(1920, 1080)
        timeline.onInputStreamChanged(1280, 720)

        val update = timeline.updateForFrame(21L)
        assertEquals(VideoSize(1280, 720), update.videoSize)
        assertEquals(VideoSize(1280, 720), timeline.outputVideoSize)
    }
}
