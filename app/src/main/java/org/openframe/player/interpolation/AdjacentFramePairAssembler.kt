package org.openframe.player.interpolation

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two adjacent source frames whose leases are independently retained for a
 * processing operation. Closing the pair releases both retained lease tokens.
 */
class FramePair internal constructor(
    val previous: FrameDescriptor,
    val current: FrameDescriptor,
    private val previousLease: RetainableFrameBufferLease,
    private val currentLease: RetainableFrameBufferLease
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    init {
        require(current.presentationTimeUs > previous.presentationTimeUs) {
            "Frame pair timestamps must be strictly increasing"
        }
    }

    val previousBufferLease: RetainableFrameBufferLease
        get() {
            check(!closed.get()) { "Frame pair is closed" }
            return previousLease
        }

    val currentBufferLease: RetainableFrameBufferLease
        get() {
            check(!closed.get()) { "Frame pair is closed" }
            return currentLease
        }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        var releaseFailure: Throwable? = null
        try {
            previousLease.release()
        } catch (error: Throwable) {
            releaseFailure = error
        }
        try {
            currentLease.release()
        } catch (error: Throwable) {
            if (releaseFailure == null) {
                releaseFailure = error
            } else {
                val firstFailure = releaseFailure
                if (firstFailure !== error) firstFailure.addSuppressed(error)
            }
        }
        releaseFailure?.let { throw it }
    }
}

sealed interface FramePairAssemblyResult {
    /** The first frame is now owned by the assembler; no pair exists yet. */
    data object BufferedFirstFrame : FramePairAssemblyResult

    /** A pair was created. Caller owns it and must close it after processing. */
    data class PairReady(val pair: FramePair) : FramePairAssemblyResult

    /** Incoming frame was not accepted; caller still owns its lease. */
    data object RejectedNonMonotonic : FramePairAssemblyResult

    /** Incoming frame was not accepted; caller still owns its lease. */
    data object RejectedLeaseNotRetainable : FramePairAssemblyResult

    /** Incoming frame was not accepted because the assembler is closed. */
    data object RejectedClosed : FramePairAssemblyResult
}

/**
 * Turns a monotonic frame sequence A, B, C into overlapping pairs (A,B), (B,C).
 *
 * The assembler keeps one lease token for the newest source frame. Each emitted
 * pair receives retained tokens for both frames, so closing pair (A,B) cannot
 * invalidate B while pair (B,C) is being processed. Input ownership transfers
 * only for BufferedFirstFrame and PairReady results.
 *
 * This class is not internally synchronized. Confine it to one processing thread.
 */
class AdjacentFramePairAssembler : AutoCloseable {
    private var previous: LeasedFrame? = null
    private var closed = false

    fun offer(frame: LeasedFrame): FramePairAssemblyResult {
        if (closed) return FramePairAssemblyResult.RejectedClosed

        val incomingLease = frame.bufferLease as? RetainableFrameBufferLease
            ?: return FramePairAssemblyResult.RejectedLeaseNotRetainable

        val previousFrame = previous
        if (previousFrame == null) {
            previous = frame
            return FramePairAssemblyResult.BufferedFirstFrame
        }

        if (frame.descriptor.presentationTimeUs <=
            previousFrame.descriptor.presentationTimeUs
        ) {
            return FramePairAssemblyResult.RejectedNonMonotonic
        }

        val previousLease = previousFrame.bufferLease as? RetainableFrameBufferLease
            ?: return FramePairAssemblyResult.RejectedLeaseNotRetainable

        val retainedPrevious = try {
            previousLease.retain()
        } catch (_: IllegalStateException) {
            return FramePairAssemblyResult.RejectedLeaseNotRetainable
        }

        val retainedCurrent = try {
            incomingLease.retain()
        } catch (_: IllegalStateException) {
            retainedPrevious.release()
            return FramePairAssemblyResult.RejectedLeaseNotRetainable
        }

        val pair = FramePair(
            previousFrame.descriptor,
            frame.descriptor,
            retainedPrevious,
            retainedCurrent
        )

        previousFrame.bufferLease.release()
        previous = frame
        return FramePairAssemblyResult.PairReady(pair)
    }

    /** Releases the held source frame. Use on seek/discontinuity to reset pairing. */
    fun reset() {
        val heldFrame = previous
        previous = null
        heldFrame?.bufferLease?.release()
    }

    override fun close() {
        if (closed) return
        closed = true
        reset()
    }
}
