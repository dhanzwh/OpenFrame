package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Test

class FramePipelineMetricsTest {
    @Test
    fun tracksQueueDepthAndHighWaterMark() {
        val metrics = FramePipelineMetrics()

        metrics.recordQueueDepth(2)
        metrics.recordQueueDepth(5)
        metrics.recordQueueDepth(1)

        val snapshot = metrics.snapshot()
        assertEquals(1, snapshot.currentQueueDepth)
        assertEquals(5, snapshot.peakQueueDepth)
    }

    @Test
    fun aggregatesBackendOutcomesAndLatencyWithoutSampleHistory() {
        val metrics = FramePipelineMetrics()

        metrics.recordBackendCompletion(BackendOutcome.INTERPOLATED, 10_000L, deadlineMet = true)
        metrics.recordBackendCompletion(BackendOutcome.BYPASSED, 20_000L, deadlineMet = false)
        metrics.recordBackendCompletion(BackendOutcome.FAILED, 30_000L)
        metrics.recordBackendCompletion(BackendOutcome.CANCELLED, 40_000L)

        val snapshot = metrics.snapshot()
        assertEquals(4L, snapshot.completedCount)
        assertEquals(1L, snapshot.interpolatedCount)
        assertEquals(1L, snapshot.bypassedCount)
        assertEquals(1L, snapshot.failedCount)
        assertEquals(1L, snapshot.cancelledCount)
        assertEquals(1L, snapshot.deadlineMissCount)
        assertEquals(4L, snapshot.processingSampleCount)
        assertEquals(100_000L, snapshot.totalProcessingDurationNs)
        assertEquals(40_000L, snapshot.maxProcessingDurationNs)
        assertEquals(25_000L, snapshot.averageProcessingDurationNs)
    }

    @Test
    fun emptySnapshotHasZeroAverage() {
        assertEquals(0L, FramePipelineMetrics().snapshot().averageProcessingDurationNs)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeQueueDepth() {
        FramePipelineMetrics().recordQueueDepth(-1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeProcessingDuration() {
        FramePipelineMetrics().recordBackendCompletion(BackendOutcome.FAILED, -1L)
    }
}
