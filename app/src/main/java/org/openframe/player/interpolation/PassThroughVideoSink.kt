package org.openframe.player.interpolation

import android.content.Context
import android.graphics.Bitmap
import android.view.Surface
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.VideoFrameProcessor
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Clock
import androidx.media3.common.util.Size
import androidx.media3.common.util.TimestampIterator
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.exoplayer.video.VideoSink
import java.util.concurrent.Executor

/**
 * Experimental pass-through VideoSink for Media3 1.6.1.
 *
 * This sink sends original decoder frames to the renderer's output Surface without
 * changing their presentation timestamps. It intentionally does not support effects,
 * bitmap input, or renderer wakeup listeners. It is a prototype and is not wired into
 * the application's normal ExoPlayer instance.
 *
 * The implementation uses Media3's public VideoFrameReleaseControl and keeps pending
 * VideoFrameHandler callbacks in a bounded, playback-thread-confined queue.
 */
@UnstableApi
class PassThroughVideoSink(
    context: Context,
    capacity: Int = DEFAULT_PENDING_FRAME_CAPACITY,
    allowedJoiningTimeMs: Long = DEFAULT_ALLOWED_JOINING_TIME_MS
) : VideoSink {
    private val clock: Clock = Clock.DEFAULT
    private val pendingFrames = PendingVideoFrameQueue(capacity)
    private val releaseInfo = VideoFrameReleaseControl.FrameReleaseInfo()
    private val timeline = VideoSinkStreamTimeline()
    private val releaseControl = VideoFrameReleaseControl(
        context.applicationContext,
        FRAME_TIMING_EVALUATOR,
        allowedJoiningTimeMs
    )

    private var outputSurface: Surface? = null
    private var inputFormat: Format = Format.Builder().build()
    private var outputFormat: Format = Format.Builder().build()
    private var listener: VideoSink.Listener = VideoSink.Listener.NO_OP
    private var listenerExecutor: Executor = Executor { }
    private var metadataListener: VideoFrameMetadataListener =
        VideoFrameMetadataListener { _, _, _, _ -> }
    private var bufferTimestampAdjustmentUs = 0L
    private var latestOutputPresentationTimeUs: Long? = null
    private var endOfStreamPresentationTimeUs: Long? = null
    private var released = false

    init {
        require(allowedJoiningTimeMs >= 0L) { "allowedJoiningTimeMs must not be negative" }
    }

    override fun onRendererEnabled(mayRenderStartOfStream: Boolean) {
        check(!released) { "Video sink is released" }
        releaseControl.setClock(clock)
        releaseControl.onEnabled(mayRenderStartOfStream)
    }

    override fun onRendererDisabled() {
        try {
            // VideoFrameHandler callbacks are playback-thread confined. Retire them here,
            // before the renderer releases its codec, rather than from factory cleanup.
            // The renderer releases the codec immediately after this callback. Its codec
            // teardown reclaims outstanding output buffers, so do not invoke handlers here.
            pendingFrames.discardAll(resetTimestamp = true)
            timeline.onRendererDisabled()
            latestOutputPresentationTimeUs = null
            endOfStreamPresentationTimeUs = null
        } finally {
            releaseControl.onDisabled()
        }
    }

    override fun onRendererStarted() {
        releaseControl.onStarted()
    }

    override fun onRendererStopped() {
        releaseControl.onStopped()
    }

    override fun setListener(listener: VideoSink.Listener, executor: Executor) {
        this.listener = listener
        listenerExecutor = executor
    }

    override fun initialize(sourceFormat: Format): Boolean {
        check(!released) { "Video sink is released" }
        inputFormat = sourceFormat
        return true
    }

    override fun isInitialized(): Boolean = !released

    override fun flush(resetPosition: Boolean) {
        if (resetPosition) releaseControl.reset()
        latestOutputPresentationTimeUs = null
        endOfStreamPresentationTimeUs = null
        timeline.flush()
        pendingFrames.flush(resetTimestamp = true)
    }

    override fun isReady(rendererOtherwiseReady: Boolean): Boolean =
        releaseControl.isReady(rendererOtherwiseReady)

    override fun signalEndOfCurrentInputStream() {
        endOfStreamPresentationTimeUs = timeline.latestInputPresentationTimeUs
    }

    override fun signalEndOfInput() {
        // The renderer signals the end of each stream through signalEndOfCurrentInputStream.
    }

    override fun isEnded(): Boolean =
        endOfStreamPresentationTimeUs != null &&
            latestOutputPresentationTimeUs == endOfStreamPresentationTimeUs

    override fun getInputSurface(): Surface =
        checkNotNull(outputSurface) { "Output surface is not set" }

    override fun setVideoFrameMetadataListener(videoFrameMetadataListener: VideoFrameMetadataListener) {
        metadataListener = videoFrameMetadataListener
    }

    override fun setPlaybackSpeed(speed: Float) {
        releaseControl.setPlaybackSpeed(speed)
    }

    override fun setVideoEffects(videoEffects: List<Effect>) {
        if (videoEffects.isNotEmpty()) {
            throw UnsupportedOperationException("PassThroughVideoSink does not support video effects")
        }
    }

    override fun setStreamTimestampInfo(
        streamStartPositionUs: Long,
        bufferTimestampAdjustmentUs: Long
    ) {
        timeline.setStreamTimestampInfo(streamStartPositionUs)
        this.bufferTimestampAdjustmentUs = bufferTimestampAdjustmentUs
    }

    override fun setOutputSurfaceInfo(outputSurface: Surface, outputResolution: Size) {
        this.outputSurface = outputSurface
        releaseControl.setOutputSurface(outputSurface)
    }

    override fun clearOutputSurfaceInfo() {
        outputSurface = null
        releaseControl.setOutputSurface(null)
    }

    override fun setChangeFrameRateStrategy(changeFrameRateStrategy: Int) {
        releaseControl.setChangeFrameRateStrategy(changeFrameRateStrategy)
    }

    override fun enableMayRenderStartOfStream() {
        releaseControl.allowReleaseFirstFrameBeforeStarted()
    }

    override fun onInputStreamChanged(inputType: Int, format: Format, videoEffects: List<Effect>) {
        check(inputType == VideoSink.INPUT_TYPE_SURFACE) {
            "PassThroughVideoSink only supports surface input"
        }
        check(videoEffects.isEmpty()) { "PassThroughVideoSink does not support video effects" }

        timeline.onInputStreamChanged(format.width, format.height)
        if (format.frameRate != inputFormat.frameRate) {
            releaseControl.setFrameRate(format.frameRate)
        }
        inputFormat = format
        endOfStreamPresentationTimeUs = null
    }

    override fun handleInputFrame(
        framePresentationTimeUs: Long,
        isLastFrame: Boolean,
        videoFrameHandler: VideoSink.VideoFrameHandler
    ): Boolean {
        if (released) {
            videoFrameHandler.skip()
            return true
        }

        val bufferPresentationTimeUs = framePresentationTimeUs - bufferTimestampAdjustmentUs
        return when (
            pendingFrames.offer(
                bufferPresentationTimeUs,
                videoFrameHandler,
                isLastFrame
            )
        ) {
            PendingVideoFrameOfferResult.Accepted -> {
                timeline.onFrameAccepted(bufferPresentationTimeUs)
                endOfStreamPresentationTimeUs = null
                true
            }
            PendingVideoFrameOfferResult.RejectedFull -> false
            PendingVideoFrameOfferResult.RejectedClosed -> {
                videoFrameHandler.skip()
                true
            }
            PendingVideoFrameOfferResult.RejectedNonMonotonic -> {
                // A timestamp regression cannot be retried into a valid timeline.
                videoFrameHandler.skip()
                listenerExecutor.execute { listener.onFrameDropped(this) }
                true
            }
        }
    }

    override fun handleInputBitmap(inputBitmap: Bitmap, timestampIterator: TimestampIterator): Boolean {
        throw UnsupportedOperationException("PassThroughVideoSink does not support bitmap input")
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        try {
            while (true) {
                val nextFrame = pendingFrames.nextFrame ?: return
                val streamStartChanged =
                    timeline.updateStreamStartPositionForFrame(nextFrame.presentationTimeUs)
                if (streamStartChanged) {
                    releaseControl.onProcessedStreamChange()
                }
                val action = releaseControl.getFrameReleaseAction(
                    nextFrame.presentationTimeUs,
                    positionUs,
                    elapsedRealtimeUs,
                    timeline.outputStreamStartPositionUs,
                    /* isDecodeOnlyFrame= */ false,
                    nextFrame.isLastFrame,
                    releaseInfo
                )

                when (action) {
                    VideoFrameReleaseControl.FRAME_RELEASE_TRY_AGAIN_LATER,
                    VideoFrameReleaseControl.FRAME_RELEASE_IGNORE -> return

                    VideoFrameReleaseControl.FRAME_RELEASE_SKIP,
                    VideoFrameReleaseControl.FRAME_RELEASE_DROP -> {
                        val timestampUs = pendingFrames.skipNext() ?: return
                        latestOutputPresentationTimeUs = timestampUs
                        listenerExecutor.execute { listener.onFrameDropped(this) }
                    }

                    VideoFrameReleaseControl.FRAME_RELEASE_IMMEDIATELY,
                    VideoFrameReleaseControl.FRAME_RELEASE_SCHEDULED -> {
                        val renderTimestampNs =
                            if (action == VideoFrameReleaseControl.FRAME_RELEASE_IMMEDIATELY) {
                                VideoFrameProcessor.RENDER_OUTPUT_FRAME_IMMEDIATELY
                            } else {
                                releaseInfo.releaseTimeNs
                            }

                        timeline.updateVideoSizeForRenderedFrame(nextFrame.presentationTimeUs)?.let { size ->
                            outputFormat = Format.Builder()
                                .setWidth(size.width)
                                .setHeight(size.height)
                                .setSampleMimeType(MimeTypes.VIDEO_RAW)
                                .build()
                            listenerExecutor.execute { listener.onVideoSizeChanged(this, size) }
                        }

                        if (releaseControl.onFrameReleasedIsFirstFrame() && outputSurface != null) {
                            listenerExecutor.execute { listener.onFirstFrameRendered(this) }
                        }

                        metadataListener.onVideoFrameAboutToBeRendered(
                            nextFrame.presentationTimeUs,
                            clock.nanoTime(),
                            outputFormat,
                            null
                        )
                        val timestampUs = pendingFrames.renderNext(renderTimestampNs) ?: return
                        latestOutputPresentationTimeUs = timestampUs
                    }

                    else -> throw IllegalStateException("Unknown frame release action: $action")
                }
            }
        } catch (error: ExoPlaybackException) {
            throw VideoSink.VideoSinkException(error, inputFormat)
        }
    }

    override fun setWakeupListener(wakeupListener: Renderer.WakeupListener) {
        throw UnsupportedOperationException("PassThroughVideoSink does not support wakeup listeners")
    }

    override fun join(renderNextFrameImmediately: Boolean) {
        releaseControl.join(renderNextFrameImmediately)
    }

    override fun release() {
        if (released) return
        released = true
        try {
            // The renderer/codec has already been released by the owner. Do not invoke
            // stale VideoFrameHandler callbacks from the factory's cleanup thread.
            pendingFrames.closeAndDiscard()
        } finally {
            outputSurface = null
            releaseControl.onDisabled()
        }
    }

    companion object {
        const val DEFAULT_PENDING_FRAME_CAPACITY = 8
        const val DEFAULT_ALLOWED_JOINING_TIME_MS = 5_000L

        private val FRAME_TIMING_EVALUATOR =
            object : VideoFrameReleaseControl.FrameTimingEvaluator {
                override fun shouldForceReleaseFrame(
                    earlyUs: Long,
                    elapsedSinceLastReleaseUs: Long
                ): Boolean = PassThroughFrameTimingPolicy.shouldForceRelease(
                    earlyUs,
                    elapsedSinceLastReleaseUs
                )

                override fun shouldDropFrame(
                    earlyUs: Long,
                    elapsedRealtimeUs: Long,
                    isLastFrame: Boolean
                ): Boolean = PassThroughFrameTimingPolicy.shouldDrop(
                    earlyUs,
                    isLastFrame
                )

                override fun shouldIgnoreFrame(
                    earlyUs: Long,
                    positionUs: Long,
                    elapsedRealtimeUs: Long,
                    isLastFrame: Boolean,
                    treatDroppedBuffersAsSkipped: Boolean
                ): Boolean = false
            }
    }
}

internal object PassThroughFrameTimingPolicy {
    fun shouldForceRelease(earlyUs: Long, elapsedSinceLastReleaseUs: Long): Boolean =
        earlyUs < -30_000L && elapsedSinceLastReleaseUs > 100_000L

    fun shouldDrop(earlyUs: Long, isLastFrame: Boolean): Boolean =
        earlyUs < -30_000L && !isLastFrame
}
