package org.openframe.player.interpolation

import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class ObservingVideoFrameProcessorListenerTest {

    @Test
    fun observesStreamMetadataOutputCadenceAndEndWithoutChangingCallbacks() {
        val events = mutableListOf<VideoFrameProcessorEvent>()
        val forwardedTimestamps = mutableListOf<Long>()
        var forwardedEnd = false
        val downstream = object : androidx.media3.common.VideoFrameProcessor.Listener {
            override fun onOutputFrameAvailableForRendering(presentationTimeUs: Long) {
                forwardedTimestamps += presentationTimeUs
            }

            override fun onEnded() {
                forwardedEnd = true
            }
        }
        val listener = ObservingVideoFrameProcessorListener(
            downstream = downstream,
            observer = VideoFrameProcessorEventObserver(events::add)
        )
        val format = Format.Builder()
            .setWidth(1920)
            .setHeight(1080)
            .setFrameRate(30f)
            .build()

        listener.onInputStreamRegistered(
            androidx.media3.common.VideoFrameProcessor.INPUT_TYPE_SURFACE,
            format,
            emptyList()
        )
        listener.onOutputSizeChanged(1920, 1080)
        listener.onOutputFrameRateChanged(60f)
        listener.onOutputFrameAvailableForRendering(16_667L)
        listener.onOutputFrameAvailableForRendering(33_333L)
        listener.onEnded()

        assertEquals(
            listOf(
                VideoFrameProcessorEvent.InputStreamRegistered(
                    inputType = androidx.media3.common.VideoFrameProcessor.INPUT_TYPE_SURFACE,
                    width = 1920,
                    height = 1080,
                    frameRate = 30f,
                    effectCount = 0
                ),
                VideoFrameProcessorEvent.OutputSizeChanged(1920, 1080),
                VideoFrameProcessorEvent.OutputFrameRateChanged(60f),
                VideoFrameProcessorEvent.OutputFrameAvailable(16_667L),
                VideoFrameProcessorEvent.OutputFrameAvailable(33_333L),
                VideoFrameProcessorEvent.Ended
            ),
            events
        )
        assertEquals(listOf(16_667L, 33_333L), forwardedTimestamps)
        assertTrue(forwardedEnd)
    }

    @Test
    fun observerReceivesProcessingErrorMetadata() {
        val events = mutableListOf<VideoFrameProcessorEvent>()
        val listener = ObservingVideoFrameProcessorListener(
            downstream = object : androidx.media3.common.VideoFrameProcessor.Listener {},
            observer = VideoFrameProcessorEventObserver(events::add)
        )
        val error = androidx.media3.common.VideoFrameProcessingException("synthetic test failure")

        listener.onError(error)

        assertEquals(1, events.size)
        val event = events.single() as VideoFrameProcessorEvent.ProcessingFailed
        assertEquals("synthetic test failure", event.message)
        assertEquals(error.javaClass.name, event.exceptionType)
    }
}
