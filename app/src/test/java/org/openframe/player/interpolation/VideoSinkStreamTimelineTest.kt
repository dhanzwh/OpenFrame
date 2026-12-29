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
        assertTrue(timeline.updateStreamStartPositionForFrame(0L))
        assertEquals(100L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(1920, 1080), timeline.updateVideoSizeForRenderedFrame(0L))

        timeline.onFrameAccepted(10L)
        timeline.setStreamTimestampInfo(500L)
        timeline.onInputStreamChanged(1280, 720)

        assertFalse(timeline.updateStreamStartPositionForFrame(10L))
        assertNull(timeline.updateVideoSizeForRenderedFrame(10L))
        assertEquals(100L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(1920, 1080), timeline.outputVideoSize)

        assertTrue(timeline.updateStreamStartPositionForFrame(11L))
        assertEquals(500L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(1280, 720), timeline.updateVideoSizeForRenderedFrame(11L))
    }

    @Test
    fun flushRetainsLatestPendingEventsForASeekToLowerTimestamp() {
        val timeline = VideoSinkStreamTimeline()
        timeline.setStreamTimestampInfo(100L)
        timeline.onInputStreamChanged(1920, 1080)
        timeline.updateStreamStartPositionForFrame(0L)
        timeline.updateVideoSizeForRenderedFrame(0L)

        timeline.onFrameAccepted(500L)
        timeline.setStreamTimestampInfo(900L)
        timeline.onInputStreamChanged(640, 480)
        timeline.flush()

        assertTrue(timeline.updateStreamStartPositionForFrame(0L))
        assertEquals(900L, timeline.outputStreamStartPositionUs)
        assertEquals(VideoSize(640, 480), timeline.updateVideoSizeForRenderedFrame(0L))
        assertNull(timeline.latestInputPresentationTimeUs)
    }

    @Test
    fun rendererDisableResetsVideoSizeForTheNextEnableCycle() {
        val timeline = VideoSinkStreamTimeline()
        timeline.onInputStreamChanged(1920, 1080)
        assertEquals(VideoSize(1920, 1080), timeline.updateVideoSizeForRenderedFrame(0L))

        timeline.onFrameAccepted(100L)
        timeline.onRendererDisabled()
        timeline.onInputStreamChanged(1920, 1080)

        assertEquals(VideoSize(1920, 1080), timeline.updateVideoSizeForRenderedFrame(0L))
    }

    @Test
    fun skippedFrameDoesNotConsumePendingVideoSizeChange() {
        val timeline = VideoSinkStreamTimeline()
        timeline.onInputStreamChanged(1920, 1080)

        // The release-control skip path updates stream timing but does not notify video size.
        assertFalse(timeline.updateStreamStartPositionForFrame(0L))
        assertEquals(VideoSize.UNKNOWN, timeline.outputVideoSize)

        // The next frame that is actually rendered receives the pending size event.
        assertEquals(VideoSize(1920, 1080), timeline.updateVideoSizeForRenderedFrame(1L))
    }

    @Test
    fun formatChangesAreCoalescedAtTheNextFrameBoundary() {
        val timeline = VideoSinkStreamTimeline()
        timeline.onFrameAccepted(20L)
        timeline.onInputStreamChanged(1920, 1080)
        timeline.onInputStreamChanged(1280, 720)

        assertEquals(VideoSize(1280, 720), timeline.updateVideoSizeForRenderedFrame(21L))
        assertEquals(VideoSize(1280, 720), timeline.outputVideoSize)
    }
}
