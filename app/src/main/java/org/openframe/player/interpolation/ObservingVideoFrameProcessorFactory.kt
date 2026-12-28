package org.openframe.player.interpolation

import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.VideoFrameProcessor
import androidx.media3.common.util.UnstableApi

/**
 * Small immutable observations emitted by Media3's VideoFrameProcessor listener.
 *
 * These events expose stream metadata and output timestamps, not pixel data or GL texture handles.
 */
sealed interface VideoFrameProcessorEvent {
    data class InputStreamRegistered(
        val inputType: Int,
        val width: Int,
        val height: Int,
        val frameRate: Float,
        val effectCount: Int
    ) : VideoFrameProcessorEvent

    data class OutputSizeChanged(val width: Int, val height: Int) : VideoFrameProcessorEvent

    data class OutputFrameRateChanged(val framesPerSecond: Float) : VideoFrameProcessorEvent

    data class OutputFrameAvailable(val presentationTimeUs: Long) : VideoFrameProcessorEvent

    data class ProcessingFailed(
        val message: String,
        val exceptionType: String
    ) : VideoFrameProcessorEvent

    data object Ended : VideoFrameProcessorEvent
}

/** Must remain lightweight because events run on Media3's configured listener executor. */
fun interface VideoFrameProcessorEventObserver {
    fun onEvent(event: VideoFrameProcessorEvent)

    companion object {
        val NONE = VideoFrameProcessorEventObserver { }
    }
}

/**
 * Decorates a Media3 processor factory to observe lifecycle and timing callbacks.
 *
 * The delegate owns all GL work and surface handling. This adapter does not intercept pixels,
 * alter timestamps, retain frames, or change rendering decisions.
 */
@UnstableApi
class ObservingVideoFrameProcessorFactory(
    private val delegate: VideoFrameProcessor.Factory,
    private val observer: VideoFrameProcessorEventObserver
) : VideoFrameProcessor.Factory {

    override fun create(
        context: android.content.Context,
        debugViewProvider: androidx.media3.common.DebugViewProvider,
        outputColorInfo: androidx.media3.common.ColorInfo,
        renderFramesAutomatically: Boolean,
        listenerExecutor: java.util.concurrent.Executor,
        listener: VideoFrameProcessor.Listener
    ): VideoFrameProcessor {
        val observingListener = ObservingVideoFrameProcessorListener(listener, observer)
        return delegate.create(
            context,
            debugViewProvider,
            outputColorInfo,
            renderFramesAutomatically,
            listenerExecutor,
            observingListener
        )
    }
}

@UnstableApi
internal class ObservingVideoFrameProcessorListener(
    private val downstream: VideoFrameProcessor.Listener,
    private val observer: VideoFrameProcessorEventObserver
) : VideoFrameProcessor.Listener {

    override fun onInputStreamRegistered(inputType: Int, format: Format, effects: List<Effect>) {
        downstream.onInputStreamRegistered(inputType, format, effects)
        safelyObserve(
            VideoFrameProcessorEvent.InputStreamRegistered(
                inputType = inputType,
                width = format.width,
                height = format.height,
                frameRate = format.frameRate,
                effectCount = effects.size
            )
        )
    }

    override fun onOutputSizeChanged(width: Int, height: Int) {
        downstream.onOutputSizeChanged(width, height)
        safelyObserve(VideoFrameProcessorEvent.OutputSizeChanged(width, height))
    }

    override fun onOutputFrameRateChanged(frameRate: Float) {
        downstream.onOutputFrameRateChanged(frameRate)
        safelyObserve(VideoFrameProcessorEvent.OutputFrameRateChanged(frameRate))
    }

    override fun onOutputFrameAvailableForRendering(presentationTimeUs: Long) {
        downstream.onOutputFrameAvailableForRendering(presentationTimeUs)
        safelyObserve(VideoFrameProcessorEvent.OutputFrameAvailable(presentationTimeUs))
    }

    override fun onError(exception: VideoFrameProcessingException) {
        downstream.onError(exception)
        safelyObserve(
            VideoFrameProcessorEvent.ProcessingFailed(
                message = exception.message ?: "Unknown video frame processing error",
                exceptionType = exception.javaClass.name
            )
        )
    }

    override fun onEnded() {
        downstream.onEnded()
        safelyObserve(VideoFrameProcessorEvent.Ended)
    }

    private fun safelyObserve(event: VideoFrameProcessorEvent) {
        try {
            observer.onEvent(event)
        } catch (error: RuntimeException) {
            // Diagnostics must never break Media3's rendering callback path.
            android.util.Log.w(TAG, "VideoFrameProcessor observer failed", error)
        }
    }

    private companion object {
        const val TAG = "OpenFrameVfpObserver"
    }
}
