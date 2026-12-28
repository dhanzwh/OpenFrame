package org.openframe.player.playback

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.DebugViewProvider
import androidx.media3.common.VideoFrameProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.DefaultVideoFrameProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.PlaybackVideoGraphWrapper
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.exoplayer.video.VideoRendererEventListener
import org.openframe.player.interpolation.ObservingVideoFrameProcessorFactory
import org.openframe.player.interpolation.VideoFrameProcessorEventObserver

/**
 * Media3 renderer factory with an observation hook for the VideoFrameProcessor path.
 *
 * Ordinary playback remains on MediaCodecVideoRenderer. The custom processor factory is only
 * instantiated if video effects are configured and Media3 creates its processing graph.
 */
@UnstableApi
class OpenFrameRenderersFactory(
    context: Context,
    observer: VideoFrameProcessorEventObserver = VideoFrameProcessorEventObserver.NONE
) : DefaultRenderersFactory(context) {

    private val videoFrameProcessorFactory: VideoFrameProcessor.Factory =
        ObservingVideoFrameProcessorFactory(
            delegate = DefaultVideoFrameProcessor.Factory.Builder().build(),
            observer = observer
        )

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        val firstNewRendererIndex = out.size
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            out
        )

        val coreRendererIndex = (firstNewRendererIndex until out.size)
            .firstOrNull { out[it] is MediaCodecVideoRenderer }
            ?: return

        val rendererBuilder = MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(getCodecAdapterFactory())
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(
                DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            )
            .experimentalSetParseAv1SampleDependencies(false)
            .experimentalSetLateThresholdToDropDecoderInputUs(C.TIME_UNSET)

        out[coreRendererIndex] = OpenFrameMediaCodecVideoRenderer(
            builder = rendererBuilder,
            videoFrameProcessorFactory = videoFrameProcessorFactory
        )
    }
}

@UnstableApi
private class OpenFrameMediaCodecVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val videoFrameProcessorFactory: VideoFrameProcessor.Factory
) : MediaCodecVideoRenderer(builder) {

    override fun createPlaybackVideoGraphWrapper(
        context: Context,
        videoFrameReleaseControl: VideoFrameReleaseControl
    ): PlaybackVideoGraphWrapper {
        return PlaybackVideoGraphWrapper.Builder(context, videoFrameReleaseControl)
            .setVideoFrameProcessorFactory(videoFrameProcessorFactory)
            .build()
    }
}
