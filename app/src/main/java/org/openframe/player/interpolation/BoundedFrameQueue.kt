package org.openframe.player.interpolation

/**
 * A decoded-frame descriptor paired with a scoped claim on its backing resource.
 * Offering an accepted packet transfers responsibility for its lease to the queue.
 */
data class LeasedFrame(
    val descriptor: FrameDescriptor,
    val bufferLease: FrameBufferLease
)

/**
 * Thread-safe bounded FIFO for decoded frames awaiting pair assembly/processing.
 *
 * The queue owns leases only after a successful offer. A rejected offer leaves the
 * packet and lease with the caller. poll() transfers ownership back to the caller.
 * Frames must be offered in strictly increasing presentation-time order.
 */
class BoundedFrameQueue(
    val capacity: Int,
    private val overflowPolicy: FrameQueueOverflowPolicy = FrameQueueOverflowPolicy.DROP_OLDEST
) : AutoCloseable {
    private val lock = Any()
    private val frames = ArrayDeque<LeasedFrame>()
    private var closed = false
    private var lastAcceptedPresentationTimeUs: Long? = null

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    val size: Int
        get() = synchronized(lock) { frames.size }

    val isClosed: Boolean
        get() = synchronized(lock) { closed }

    /**
     * Offers a frame. On DROP_OLDEST, the evicted lease is released after leaving
     * the queue lock. Rejected packets remain caller-owned and must be released
     * or retried by the caller. For DROP_OLDEST, the incoming frame is committed before
     * the evicted lease is released. If that release callback throws,
     * FrameQueueEvictionReleaseException explicitly reports that the incoming frame is
     * already queue-owned; the caller must not release it.
     */
    fun offer(frame: LeasedFrame): FrameQueueOfferResult {
        var evicted: LeasedFrame? = null
        val result = synchronized(lock) {
            if (closed) return@synchronized FrameQueueOfferResult.RejectedClosed

            val timestampUs = frame.descriptor.presentationTimeUs
            val previousTimestampUs = lastAcceptedPresentationTimeUs
            if (previousTimestampUs != null && timestampUs <= previousTimestampUs) {
                return@synchronized FrameQueueOfferResult.RejectedNonMonotonic
            }

            if (frames.size == capacity) {
                if (overflowPolicy == FrameQueueOverflowPolicy.REJECT_NEWEST) {
                    return@synchronized FrameQueueOfferResult.RejectedFull
                }
                evicted = frames.removeFirst()
            }

            frames.addLast(frame)
            lastAcceptedPresentationTimeUs = timestampUs
            evicted?.let {
                FrameQueueOfferResult.AcceptedAfterDropping(it.descriptor.presentationTimeUs)
            } ?: FrameQueueOfferResult.Accepted
        }
        evicted?.let { removed ->
            try {
                removed.bufferLease.release()
            } catch (error: Exception) {
                throw FrameQueueEvictionReleaseException(
                    acceptedPresentationTimeUs = frame.descriptor.presentationTimeUs,
                    droppedPresentationTimeUs = removed.descriptor.presentationTimeUs,
                    cause = error
                )
            }
        }
        return result
    }

    /** Removes the oldest frame and transfers its lease to the caller. */
    fun poll(): LeasedFrame? = synchronized(lock) {
        if (frames.isEmpty()) null else frames.removeFirst()
    }

    /**
     * Releases all queued leases. Every release is attempted even if an earlier
     * callback throws; the first failure is rethrown with later failures suppressed.
     * By default, timestamp ordering continues across clear; pass resetTimestamp=true
     * after a seek or a known stream discontinuity.
     */
    fun clear(resetTimestamp: Boolean = false) {
        val removed = synchronized(lock) {
            val snapshot = frames.toList()
            frames.clear()
            if (resetTimestamp) lastAcceptedPresentationTimeUs = null
            snapshot
        }
        releaseAll(removed)
    }

    /**
     * Closes the queue and releases every frame it still owns. State is closed before
     * callbacks run, so a callback failure cannot make the queue reusable. Idempotent.
     */
    override fun close() {
        val removed = synchronized(lock) {
            if (closed) return
            closed = true
            val snapshot = frames.toList()
            frames.clear()
            snapshot
        }
        releaseAll(removed)
    }

    private fun releaseAll(removed: List<LeasedFrame>) {
        var failure: Throwable? = null
        removed.forEach { frame ->
            try {
                frame.bufferLease.release()
            } catch (error: Throwable) {
                if (failure == null) failure = error else if (failure !== error) failure!!.addSuppressed(error)
            }
        }
        failure?.let { throw it }
    }
}

class FrameQueueEvictionReleaseException(
    val acceptedPresentationTimeUs: Long,
    val droppedPresentationTimeUs: Long,
    cause: Throwable
) : IllegalStateException(
    "Frame $acceptedPresentationTimeUs was accepted, but evicted frame " +
        "$droppedPresentationTimeUs failed to release",
    cause
)

enum class FrameQueueOverflowPolicy {
    /** Keep the freshest frames and release the oldest queued lease. */
    DROP_OLDEST,

    /** Reject the incoming frame without taking ownership of its lease. */
    REJECT_NEWEST
}

sealed interface FrameQueueOfferResult {
    data object Accepted : FrameQueueOfferResult
    data class AcceptedAfterDropping(val droppedPresentationTimeUs: Long) : FrameQueueOfferResult
    data object RejectedFull : FrameQueueOfferResult
    data object RejectedClosed : FrameQueueOfferResult
    data object RejectedNonMonotonic : FrameQueueOfferResult
}
