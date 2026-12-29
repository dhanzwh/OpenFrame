package org.openframe.player.interpolation

import androidx.media3.common.C
import androidx.media3.common.VideoSize
import androidx.media3.common.util.TimedValueQueue
import androidx.media3.common.util.UnstableApi

/**
 * Associates stream-start and video-size changes with the first frame they affect.
 *
 * Media3 may announce a new stream or format while frames from the previous stream
 * are still queued. Applying those changes immediately would schedule old frames using
 * the new stream's timing metadata or report the wrong size. Events are therefore
 * timestamped at the boundary immediately after the latest accepted input frame.
 */
@UnstableApi
internal class VideoSinkStreamTimeline {
    private val streamStartPositionsUs = TimedValueQueue<Long>()
    private val videoSizes = TimedValueQueue<VideoSize>()

    private var inputStreamStartPositionUs = C.TIME_UNSET
    private var inputVideoSize = VideoSize.UNKNOWN

    var outputStreamStartPositionUs: Long = 0L
        private set

    var outputVideoSize: VideoSize = VideoSize.UNKNOWN
        private set

    var latestInputPresentationTimeUs: Long? = null
        private set

    fun setStreamTimestampInfo(streamStartPositionUs: Long) {
        if (streamStartPositionUs != inputStreamStartPositionUs) {
            streamStartPositionsUs.add(nextEventTimestampUs(), streamStartPositionUs)
            inputStreamStartPositionUs = streamStartPositionUs
        }
    }

    fun onInputStreamChanged(width: Int, height: Int) {
        val newSize = VideoSize(width, height)
        if (newSize != inputVideoSize) {
            videoSizes.add(nextEventTimestampUs(), newSize)
            inputVideoSize = newSize
        }
    }

    fun onFrameAccepted(presentationTimeUs: Long) {
        latestInputPresentationTimeUs = presentationTimeUs
    }

    /** Applies stream timing metadata before evaluating this frame's release action. */
    fun updateStreamStartPositionForFrame(presentationTimeUs: Long): Boolean {
        val newStreamStartPositionUs =
            streamStartPositionsUs.pollFloor(presentationTimeUs)
        val changed = newStreamStartPositionUs != null &&
            newStreamStartPositionUs != outputStreamStartPositionUs
        if (changed) {
            outputStreamStartPositionUs = checkNotNull(newStreamStartPositionUs)
        }
        return changed
    }

    /** Applies a pending size event only when this frame is actually rendered. */
    fun updateVideoSizeForRenderedFrame(presentationTimeUs: Long): VideoSize? {
        val newVideoSize = videoSizes.pollFloor(presentationTimeUs)
        if (newVideoSize != null &&
            newVideoSize != VideoSize.UNKNOWN &&
            newVideoSize != outputVideoSize
        ) {
            outputVideoSize = newVideoSize
            return outputVideoSize
        }
        return null
    }

    /**
     * Clears the accepted-frame boundary and preserves the latest pending stream/size
     * event at timestamp zero, so a seek can begin on a lower presentation timestamp.
     */
    fun flush() {
        latestInputPresentationTimeUs = null
        retainLatestAtZero(streamStartPositionsUs)
        retainLatestAtZero(videoSizes)
    }

    /** Resets output-size state so the next enabled stream reports its size again. */
    fun onRendererDisabled() {
        latestInputPresentationTimeUs = null
        videoSizes.clear()
        inputVideoSize = VideoSize.UNKNOWN
        outputVideoSize = VideoSize.UNKNOWN
        retainLatestAtZero(streamStartPositionsUs)
    }

    private fun nextEventTimestampUs(): Long {
        val latest = latestInputPresentationTimeUs ?: return 0L
        return if (latest == Long.MAX_VALUE) Long.MAX_VALUE else latest + 1L
    }

    private fun <T : Any> retainLatestAtZero(queue: TimedValueQueue<T>) {
        if (queue.size() == 0) return
        var latest: T? = null
        while (queue.size() > 0) {
            latest = queue.pollFirst()
        }
        latest?.let { queue.add(0L, it) }
    }
}

