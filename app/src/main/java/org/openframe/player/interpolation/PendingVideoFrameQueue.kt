package org.openframe.player.interpolation

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoSink
import java.util.ArrayDeque

/**
 * Bounded FIFO for the callbacks representing decoded frames received by a VideoSink.
 *
 * The queue is confined to the sink's playback thread. Every handler accepted by the
 * queue is consumed exactly once by renderNext, skipNext, flush, or close. A handler
 * rejected by offer is skipped immediately so the renderer is never left waiting for
 * an output buffer that this queue cannot retain.
 *
 * Presentation timestamps must be non-decreasing. Equal timestamps are allowed because
 * this layer preserves Media3's input order rather than treating timestamps as unique IDs.
 */
@UnstableApi
class PendingVideoFrameQueue(
    val capacity: Int
) : AutoCloseable {
    private data class PendingFrame(
        val presentationTimeUs: Long,
        val handler: VideoSink.VideoFrameHandler
    )

    private val frames = ArrayDeque<PendingFrame>()
    private var closed = false
    private var lastAcceptedPresentationTimeUs: Long? = null

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    val size: Int
        get() = frames.size

    val isClosed: Boolean
        get() = closed

    /**
     * Transfers the handler to the queue on acceptance. On every rejection, the handler
     * is skipped before this method returns and is not retained by the queue.
     */
    fun offer(
        presentationTimeUs: Long,
        handler: VideoSink.VideoFrameHandler
    ): PendingVideoFrameOfferResult {
        if (closed) {
            handler.skip()
            return PendingVideoFrameOfferResult.RejectedClosed
        }

        val previousTimestampUs = lastAcceptedPresentationTimeUs
        if (previousTimestampUs != null && presentationTimeUs < previousTimestampUs) {
            handler.skip()
            return PendingVideoFrameOfferResult.RejectedNonMonotonic
        }

        if (frames.size == capacity) {
            handler.skip()
            return PendingVideoFrameOfferResult.RejectedFull
        }

        frames.addLast(PendingFrame(presentationTimeUs, handler))
        lastAcceptedPresentationTimeUs = presentationTimeUs
        return PendingVideoFrameOfferResult.Accepted
    }

    /** Renders the oldest queued frame and returns its original presentation timestamp. */
    fun renderNext(renderTimeNs: Long): Long? {
        val frame = if (frames.isEmpty()) null else frames.removeFirst()
        frame ?: return null
        frame.handler.render(renderTimeNs)
        return frame.presentationTimeUs
    }

    /** Skips the oldest queued frame and returns its presentation timestamp. */
    fun skipNext(): Long? {
        val frame = if (frames.isEmpty()) null else frames.removeFirst()
        frame ?: return null
        frame.handler.skip()
        return frame.presentationTimeUs
    }

    /**
     * Skips every pending frame. Reset timestamp ordering after a seek or known
     * presentation-timeline discontinuity; otherwise preserve ordering across the flush.
     */
    fun flush(resetTimestamp: Boolean = false) {
        val removed = frames.toList()
        frames.clear()
        if (resetTimestamp) lastAcceptedPresentationTimeUs = null
        skipAll(removed)
    }

    /**
     * Closes the queue before callbacks run, then skips every frame still owned.
     * Idempotent, including when a handler callback throws.
     */
    override fun close() {
        if (closed) return
        closed = true
        flush()
    }

    private fun skipAll(removed: List<PendingFrame>) {
        var failure: Throwable? = null
        removed.forEach { frame ->
            try {
                frame.handler.skip()
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure!!.addSuppressed(error)
            }
        }
        failure?.let { throw it }
    }
}

sealed interface PendingVideoFrameOfferResult {
    data object Accepted : PendingVideoFrameOfferResult
    data object RejectedFull : PendingVideoFrameOfferResult
    data object RejectedClosed : PendingVideoFrameOfferResult
    data object RejectedNonMonotonic : PendingVideoFrameOfferResult
}
