package org.openframe.player.interpolation

/**
 * Bounded, allocation-light counters for observing the frame pipeline.
 *
 * This collector stores aggregates only; it never retains frame objects or an
 * unbounded history of samples. Calls may come from different pipeline threads.
 */
class FramePipelineMetrics {
    private var currentQueueDepth = 0
    private var peakQueueDepth = 0
    private var completedCount = 0L
    private var interpolatedCount = 0L
    private var bypassedCount = 0L
    private var failedCount = 0L
    private var cancelledCount = 0L
    private var deadlineMissCount = 0L
    private var processingSampleCount = 0L
    private var totalProcessingDurationNs = 0L
    private var maxProcessingDurationNs = 0L

    /** Records the latest queue depth and updates its high-water mark. */
    @Synchronized
    fun recordQueueDepth(depth: Int) {
        require(depth >= 0) { "Queue depth must not be negative" }
        currentQueueDepth = depth
        if (depth > peakQueueDepth) peakQueueDepth = depth
    }

    /**
     * Records one terminal backend completion.
     *
     * Pass deadlineMet as null when the request had no deadline or the scheduler
     * cannot determine whether it was met. Duration must be measured with a
     * monotonic clock, not wall-clock time or media presentation timestamps.
     */
    @Synchronized
    fun recordBackendCompletion(
        outcome: BackendOutcome,
        processingDurationNs: Long,
        deadlineMet: Boolean? = null
    ) {
        require(processingDurationNs >= 0L) { "Processing duration must not be negative" }

        completedCount = incrementSaturated(completedCount)
        when (outcome) {
            BackendOutcome.INTERPOLATED -> interpolatedCount = incrementSaturated(interpolatedCount)
            BackendOutcome.BYPASSED -> bypassedCount = incrementSaturated(bypassedCount)
            BackendOutcome.FAILED -> failedCount = incrementSaturated(failedCount)
            BackendOutcome.CANCELLED -> cancelledCount = incrementSaturated(cancelledCount)
        }
        if (deadlineMet == false) deadlineMissCount = incrementSaturated(deadlineMissCount)

        processingSampleCount = incrementSaturated(processingSampleCount)
        totalProcessingDurationNs = addSaturated(totalProcessingDurationNs, processingDurationNs)
        if (processingDurationNs > maxProcessingDurationNs) {
            maxProcessingDurationNs = processingDurationNs
        }
    }

    @Synchronized
    fun snapshot(): FramePipelineMetricsSnapshot = FramePipelineMetricsSnapshot(
        currentQueueDepth = currentQueueDepth,
        peakQueueDepth = peakQueueDepth,
        completedCount = completedCount,
        interpolatedCount = interpolatedCount,
        bypassedCount = bypassedCount,
        failedCount = failedCount,
        cancelledCount = cancelledCount,
        deadlineMissCount = deadlineMissCount,
        processingSampleCount = processingSampleCount,
        totalProcessingDurationNs = totalProcessingDurationNs,
        maxProcessingDurationNs = maxProcessingDurationNs
    )

    private fun incrementSaturated(value: Long): Long =
        if (value == Long.MAX_VALUE) value else value + 1L

    private fun addSaturated(left: Long, right: Long): Long =
        if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
}

enum class BackendOutcome {
    INTERPOLATED,
    BYPASSED,
    FAILED,
    CANCELLED
}

/** Immutable aggregate snapshot. No per-frame history is retained. */
data class FramePipelineMetricsSnapshot(
    val currentQueueDepth: Int,
    val peakQueueDepth: Int,
    val completedCount: Long,
    val interpolatedCount: Long,
    val bypassedCount: Long,
    val failedCount: Long,
    val cancelledCount: Long,
    val deadlineMissCount: Long,
    val processingSampleCount: Long,
    val totalProcessingDurationNs: Long,
    val maxProcessingDurationNs: Long
) {
    val averageProcessingDurationNs: Long
        get() = if (processingSampleCount == 0L) 0L
        else totalProcessingDurationNs / processingSampleCount
}
