package org.openframe.player.interpolation

import java.util.ArrayDeque

/**
 * Maps ImageReader producer timestamps to Media3 presentation timestamps after explicit
 * matched-frame calibration.
 *
 * ImageReader timestamps are nanoseconds and may use a different clock origin from Media3.
 * This mapper learns a stable constant offset from matched pairs supplied by the acquisition
 * layer. It never guesses an offset and returns null until enough stable samples are observed.
 *
 * A large offset change resets calibration instead of silently producing incorrect PTS.
 */
class ImageTimestampMapper(
    val requiredStableSamples: Int = DEFAULT_REQUIRED_STABLE_SAMPLES,
    val maximumOffsetDriftNs: Long = DEFAULT_MAXIMUM_OFFSET_DRIFT_NS
) {
    private val offsetsNs = ArrayDeque<Long>()

    init {
        require(requiredStableSamples >= 3) { "At least three calibration samples are required" }
        require(maximumOffsetDriftNs >= 0L) { "maximumOffsetDriftNs must not be negative" }
    }

    @get:Synchronized
    val calibrationSampleCount: Int
        get() = offsetsNs.size

    @get:Synchronized
    val isCalibrated: Boolean
        get() = offsetsNs.size == requiredStableSamples

    @get:Synchronized
    val offsetNs: Long?
        get() = if (offsetsNs.size == requiredStableSamples) medianOffsetNs() else null

    /**
     * Adds a pair already known to represent the same frame.
     *
     * Returns true when the rolling calibration window is full and stable. If a sample
     * differs from the existing median by more than maximumOffsetDriftNs, the window is
     * reset to that sample and calibration must be earned again.
     */
    @Synchronized
    fun observeMatchedSample(
        imageTimestampNs: Long,
        presentationTimeUs: Long
    ): Boolean {
        require(imageTimestampNs >= 0L) { "Image timestamp must not be negative" }
        require(presentationTimeUs >= 0L) { "Presentation timestamp must not be negative" }
        require(presentationTimeUs <= Long.MAX_VALUE / NANOS_PER_MICROSECOND) {
            "Presentation timestamp overflows nanosecond conversion"
        }

        val presentationTimestampNs = presentationTimeUs * NANOS_PER_MICROSECOND
        val observedOffsetNs = Math.subtractExact(imageTimestampNs, presentationTimestampNs)

        if (offsetsNs.isNotEmpty() && exceedsDrift(observedOffsetNs, medianOffsetNs())) {
            offsetsNs.clear()
        }

        offsetsNs.addLast(observedOffsetNs)
        while (offsetsNs.size > requiredStableSamples) {
            offsetsNs.removeFirst()
        }
        return isCalibrated
    }

    /** Converts an ImageReader timestamp only after calibration is stable. */
    @Synchronized
    fun toPresentationTimeUs(imageTimestampNs: Long): Long? {
        require(imageTimestampNs >= 0L) { "Image timestamp must not be negative" }
        if (!isCalibrated) return null

        val presentationTimestampNs = try {
            Math.subtractExact(imageTimestampNs, medianOffsetNs())
        } catch (_: ArithmeticException) {
            return null
        }
        if (presentationTimestampNs < 0L) return null

        return presentationTimestampNs / NANOS_PER_MICROSECOND
    }

    @Synchronized
    fun reset() {
        offsetsNs.clear()
    }

    private fun medianOffsetNs(): Long {
        val sorted = offsetsNs.toList().sorted()
        return sorted[sorted.size / 2]
    }

    private fun exceedsDrift(observed: Long, baseline: Long): Boolean {
        val difference = try {
            if (observed >= baseline) {
                Math.subtractExact(observed, baseline)
            } else {
                Math.subtractExact(baseline, observed)
            }
        } catch (_: ArithmeticException) {
            return true
        }
        return difference > maximumOffsetDriftNs
    }

    companion object {
        const val DEFAULT_REQUIRED_STABLE_SAMPLES = 5
        const val DEFAULT_MAXIMUM_OFFSET_DRIFT_NS = 1_000_000L
        private const val NANOS_PER_MICROSECOND = 1_000L
    }
}
