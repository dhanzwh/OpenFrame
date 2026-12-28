package org.openframe.player.interpolation

/** Plans timestamps for frames inserted between two decoded source frames. */
object FrameTimingPlanner {
    /**
     * Returns factor - 1 timestamps strictly between the source timestamps.
     * This is timing infrastructure only; it does not synthesize or render pixels.
     */
    fun intermediateTimestampsUs(
        previousPresentationTimeUs: Long,
        currentPresentationTimeUs: Long,
        interpolationFactor: Int
    ): List<Long> {
        require(interpolationFactor in MIN_FACTOR..MAX_FACTOR) {
            "interpolationFactor must be between $MIN_FACTOR and $MAX_FACTOR"
        }
        require(previousPresentationTimeUs >= 0L) { "previousPresentationTimeUs must not be negative" }
        require(currentPresentationTimeUs > previousPresentationTimeUs) {
            "currentPresentationTimeUs must be greater than previousPresentationTimeUs"
        }
        val intervalUs = currentPresentationTimeUs - previousPresentationTimeUs
        if (intervalUs < interpolationFactor.toLong()) return emptyList()
        val divisor = interpolationFactor.toLong()
        val wholePart = intervalUs / divisor
        val remainder = intervalUs % divisor
        return (1 until interpolationFactor).map { step ->
            previousPresentationTimeUs + wholePart * step + (remainder * step) / divisor
        }
    }

    private const val MIN_FACTOR = 2
    private const val MAX_FACTOR = 8
}
