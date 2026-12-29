package org.openframe.player.interpolation

import android.content.Context
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.ArrayList
import java.util.Collections

/**
 * Experimental renderer factory that replaces Media3's primary platform video renderer
 * with one configured to use [PassThroughVideoSink].
 *
 * The standard player does not use this factory yet. Keep it opt-in until physical-device
 * playback verifies surface lifecycle, audio/video synchronization and seek behavior.
 */
@UnstableApi
class OpenFrameRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    private val ownedSinks = Collections.synchronizedList(mutableListOf<PassThroughVideoSink>())
    private var sinksReleased = false

    /**
     * Releases custom sinks created by this factory. Call only after the owning ExoPlayer
     * has been released; MediaCodecVideoRenderer does not own caller-supplied VideoSink instances.
     */
    fun releaseOwnedSinks() {
        val sinks = synchronized(ownedSinks) {
            if (sinksReleased) return
            sinksReleased = true
            ownedSinks.toList().also { ownedSinks.clear() }
        }
        var failure: Throwable? = null
        sinks.forEach { sink ->
            try {
                sink.release()
            } catch (error: Throwable) {
                if (failure == null) failure = error else if (failure !== error) failure!!.addSuppressed(error)
            }
        }
        failure?.let { throw it }
    }

    private fun createOwnedSink(context: Context, allowedJoiningTimeMs: Long): PassThroughVideoSink =
        PassThroughVideoSink(
            context = context,
            allowedJoiningTimeMs = allowedJoiningTimeMs
        ).also { sink ->
            synchronized(ownedSinks) {
                check(!sinksReleased) { "Renderer factory has already released its sinks" }
                ownedSinks.add(sink)
            }
        }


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
        // Let Media3 retain its extension-renderer ordering and configuration, then replace
        // only the primary MediaCodec renderer with the sink-enabled equivalent.
        val renderers = ArrayList<Renderer>()
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            renderers
        )

        val primaryCodecRendererIndex = renderers.indexOfFirst {
            it.javaClass == MediaCodecVideoRenderer::class.java
        }
        if (primaryCodecRendererIndex >= 0) {
            renderers[primaryCodecRendererIndex] = buildSinkEnabledRenderer(
                context,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs
            )
        }
        out.addAll(renderers)
    }

    override fun buildSecondaryVideoRenderer(
        renderer: Renderer,
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long
    ): Renderer? {
        if (renderer.javaClass == MediaCodecVideoRenderer::class.java) {
            return buildSinkEnabledRenderer(
                context,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs
            )
        }
        return super.buildSecondaryVideoRenderer(
            renderer,
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs
        )
    }

    private fun buildSinkEnabledRenderer(
        context: Context,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long
    ): MediaCodecVideoRenderer =
        MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(
                DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            )
            .setVideoSink(createOwnedSink(context, allowedVideoJoiningTimeMs))
            .build()
}
