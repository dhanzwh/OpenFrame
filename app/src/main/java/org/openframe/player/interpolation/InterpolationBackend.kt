package org.openframe.player.interpolation

import java.util.ArrayList
import java.util.Collections

/**
 * Immutable request for one adjacent source-frame pair.
 *
 * outputDeadlineRealtimeNs is an optional monotonic-clock deadline supplied by
 * the scheduler. It is not a media presentation timestamp.
 */
data class InterpolationRequest(
    val factor: Int,
    val outputDeadlineRealtimeNs: Long? = null
) {
    init {
        require(factor in MIN_FACTOR..MAX_FACTOR) {
            "factor must be between $MIN_FACTOR and $MAX_FACTOR"
        }
        require(outputDeadlineRealtimeNs == null || outputDeadlineRealtimeNs >= 0L) {
            "outputDeadlineRealtimeNs must not be negative"
        }
    }

    companion object {
        const val MIN_FACTOR = 2
        const val MAX_FACTOR = 8
    }
}

/**
 * Successful backend output. The list contains only synthesized intermediate
 * frames; the original source frames remain available to the playback scheduler.
 *
 * Construction snapshots and protects the list so callers cannot mutate a
 * validated output after its cadence and ownership contract has been checked.
 * This validates metadata only; the backend remains responsible for pixel synthesis.
 */
class InterpolationOutput(
    val previousPresentationTimeUs: Long,
    val currentPresentationTimeUs: Long,
    val factor: Int,
    intermediateFrames: List<LeasedFrame>
) {
    val intermediateFrames: List<LeasedFrame> =
        Collections.unmodifiableList(ArrayList(intermediateFrames))

    init {
        require(previousPresentationTimeUs >= 0L)
        require(currentPresentationTimeUs > previousPresentationTimeUs)
        require(factor in InterpolationRequest.MIN_FACTOR..InterpolationRequest.MAX_FACTOR)
        require(this.intermediateFrames.size == factor - 1) {
            "Factor $factor requires ${factor - 1} intermediate frames"
        }

        val expectedTimestampsUs = FrameTimingPlanner.intermediateTimestampsUs(
            previousPresentationTimeUs,
            currentPresentationTimeUs,
            factor
        )
        val actualTimestampsUs = this.intermediateFrames.map { it.descriptor.presentationTimeUs }
        require(actualTimestampsUs == expectedTimestampsUs) {
            "Intermediate timestamps must exactly match the planned cadence: " +
                "expected $expectedTimestampsUs, got $actualTimestampsUs"
        }
    }

    // Preserve the original data-class value API while snapshotting the input list.
    operator fun component1(): Long = previousPresentationTimeUs
    operator fun component2(): Long = currentPresentationTimeUs
    operator fun component3(): Int = factor
    operator fun component4(): List<LeasedFrame> = intermediateFrames

    fun copy(
        previousPresentationTimeUs: Long = this.previousPresentationTimeUs,
        currentPresentationTimeUs: Long = this.currentPresentationTimeUs,
        factor: Int = this.factor,
        intermediateFrames: List<LeasedFrame> = this.intermediateFrames
    ): InterpolationOutput = InterpolationOutput(
        previousPresentationTimeUs,
        currentPresentationTimeUs,
        factor,
        intermediateFrames
    )

    override fun equals(other: Any?): Boolean =
        this === other || (other is InterpolationOutput &&
            previousPresentationTimeUs == other.previousPresentationTimeUs &&
            currentPresentationTimeUs == other.currentPresentationTimeUs &&
            factor == other.factor &&
            intermediateFrames == other.intermediateFrames)

    override fun hashCode(): Int {
        var result = previousPresentationTimeUs.hashCode()
        result = 31 * result + currentPresentationTimeUs.hashCode()
        result = 31 * result + factor
        result = 31 * result + intermediateFrames.hashCode()
        return result
    }

    override fun toString(): String =
        "InterpolationOutput(previousPresentationTimeUs=$previousPresentationTimeUs, " +
            "currentPresentationTimeUs=$currentPresentationTimeUs, factor=$factor, " +
            "intermediateFrames=$intermediateFrames)"
}

data class BackendCapability(
    val supported: Boolean,
    val reason: BackendBypassReason? = null
) {
    init {
        require(supported == (reason == null)) {
            "Supported capability must not have a bypass reason, and unsupported capability must have one"
        }
    }

    companion object {
        val SUPPORTED = BackendCapability(supported = true)

        fun unsupported(reason: BackendBypassReason) =
            BackendCapability(supported = false, reason = reason)
    }
}

enum class BackendBypassReason {
    UNSUPPORTED_PIXEL_FORMAT,
    UNSUPPORTED_BIT_DEPTH,
    UNSUPPORTED_GEOMETRY,
    UNSUPPORTED_COLOR_SPACE,
    UNSUPPORTED_INTERPOLATION_FACTOR,
    INSUFFICIENT_BUFFER_CAPACITY,
    SCENE_CUT,
    DEADLINE_UNACHIEVABLE,
    BACKEND_UNAVAILABLE
}

enum class BackendFailureReason {
    PROCESSING_ERROR,
    RESOURCE_EXHAUSTED,
    DEVICE_LOST,
    INTERNAL_ERROR
}

/**
 * Completion of an accepted backend submission.
 *
 * Interpolated: backend has closed the input FramePair; caller owns every output
 * frame lease in InterpolationOutput.
 * Bypassed/Failed/Cancelled: ownership of the original FramePair transfers back
 * to the callback receiver, which must close it or pass it to the bypass renderer.
 */
sealed interface BackendCompletion {
    data class Interpolated(val output: InterpolationOutput) : BackendCompletion
    data class Bypassed(
        val pair: FramePair,
        val reason: BackendBypassReason
    ) : BackendCompletion
    data class Failed(
        val pair: FramePair,
        val reason: BackendFailureReason
    ) : BackendCompletion
    data class Cancelled(val pair: FramePair) : BackendCompletion
}

fun interface BackendCompletionCallback {
    fun onComplete(completion: BackendCompletion)
}

sealed interface BackendSubmissionResult {
    /** Backend owns pair from this point and must invoke callback exactly once. */
    data object Accepted : BackendSubmissionResult

    /** Submission was not accepted; caller still owns pair. */
    data class Rejected(val reason: BackendBypassReason) : BackendSubmissionResult
}

/**
 * Asynchronous frame interpolation contract. No production implementation exists.
 *
 * Implementations must:
 * - Check capabilities without taking ownership of inputs.
 * - Return Rejected without retaining or closing the pair.
 * - For Accepted, own the pair and invoke callback exactly once.
 * - Close the input pair before delivering Interpolated output.
 * - Transfer output-frame leases to the callback receiver.
 * - Return the original pair in Bypassed, Failed or Cancelled completions.
 * - Make cancel idempotent; cancellation still completes through the callback.
 * - On close, reject new work and complete every accepted request exactly once.
 *
 * Callbacks may arrive on a backend worker thread. Callers must dispatch rendering
 * and UI updates to their appropriate threads. Implementations must never block
 * the UI thread.
 */
interface InterpolationBackend : AutoCloseable {
    fun queryCapabilities(
        frame: FrameDescriptor,
        request: InterpolationRequest
    ): BackendCapability

    fun submit(
        requestId: Long,
        pair: FramePair,
        request: InterpolationRequest,
        callback: BackendCompletionCallback
    ): BackendSubmissionResult

    /** Returns true only when a pending request accepted the cancellation signal. */
    fun cancel(requestId: Long): Boolean

    override fun close()
}
