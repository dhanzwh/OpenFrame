package org.openframe.player.interpolation

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Fits a bounded affine mapping from ImageReader producer timestamps to Media3 PTS.
 *
 * Matched samples are supplied by the acquisition layer after it pairs each delivered
 * Image with its corresponding VideoFrameHandler frame. The clock relationship is
 * modelled as PTS_ns = intercept + scale * imageTimestampNs, rather than assuming a
 * constant offset. This permits a stable playback speed other than 1x.
 *
 * The fit is accepted only after a bounded sample window has a low maximum residual.
 * A seek, timestamp regression, speed change or clock discontinuity invalidates the
 * fit. Until calibration is stable, mapping returns null instead of guessing.
 *
 * This is a metadata association utility, not proof that a particular decoder/device
 * produces a stable clock relationship. Validate matched samples on the target device.
 */
class ImageTimestampMapper(
    val requiredStableSamples: Int = DEFAULT_REQUIRED_STABLE_SAMPLES,
    val maximumResidualNs: Long = DEFAULT_MAXIMUM_RESIDUAL_NS,
    val minimumClockScale: Double = DEFAULT_MINIMUM_CLOCK_SCALE,
    val maximumClockScale: Double = DEFAULT_MAXIMUM_CLOCK_SCALE
) {
    private data class Sample(
        val imageTimestampNs: Long,
        val presentationTimestampNs: Long
    )

    private data class ClockModel(
        val anchorImageTimestampNs: Long,
        val presentationTimeAtAnchorNs: Double,
        val scale: Double,
        val maximumResidualNs: Double
    )

    private val samples = ArrayDeque<Sample>()
    private var calibratedModel: ClockModel? = null

    init {
        require(requiredStableSamples >= 3) { "At least three calibration samples are required" }
        require(maximumResidualNs >= 0L) { "maximumResidualNs must not be negative" }
        require(minimumClockScale.isFinite() && minimumClockScale > 0.0)
        require(maximumClockScale.isFinite() && maximumClockScale >= minimumClockScale)
    }

    @get:Synchronized
    val calibrationSampleCount: Int
        get() = samples.size

    @get:Synchronized
    val isCalibrated: Boolean
        get() = calibratedModel != null

    /** Estimated PTS-nanoseconds per ImageReader timestamp nanosecond. */
    @get:Synchronized
    val clockScale: Double?
        get() = calibratedModel?.scale

    /**
     * Adds an explicitly matched frame pair.
     *
     * Returns true only while a full sample window produces a bounded affine fit.
     * A timestamp regression discards the previous window and starts calibration again.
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
        val previous = samples.peekLast()
        if (previous != null &&
            (imageTimestampNs <= previous.imageTimestampNs ||
                presentationTimestampNs < previous.presentationTimestampNs)
        ) {
            samples.clear()
            calibratedModel = null
        }

        samples.addLast(Sample(imageTimestampNs, presentationTimestampNs))
        while (samples.size > requiredStableSamples) samples.removeFirst()

        calibratedModel = fitStableModel()
        return calibratedModel != null
    }

    /** Converts an ImageReader timestamp only after the current sample window is stable. */
    @Synchronized
    fun toPresentationTimeUs(imageTimestampNs: Long): Long? {
        require(imageTimestampNs >= 0L) { "Image timestamp must not be negative" }
        val model = calibratedModel ?: return null
        val deltaNs = imageTimestampNs.toDouble() - model.anchorImageTimestampNs.toDouble()
        val mappedNs = model.presentationTimeAtAnchorNs + deltaNs * model.scale
        if (!mappedNs.isFinite() || mappedNs < 0.0 || mappedNs >= Long.MAX_VALUE.toDouble()) {
            return null
        }
        return mappedNs.roundToLong() / NANOS_PER_MICROSECOND
    }

    /** Drops all samples. Call after seek, stream replacement or a known clock discontinuity. */
    @Synchronized
    fun reset() {
        samples.clear()
        calibratedModel = null
    }

    private fun fitStableModel(): ClockModel? {
        if (samples.size != requiredStableSamples) return null

        val first = samples.peekFirst()
        val points = samples.map { sample ->
            val x = sample.imageTimestampNs.toDouble() - first.imageTimestampNs.toDouble()
            val y = sample.presentationTimestampNs.toDouble() -
                first.presentationTimestampNs.toDouble()
            x to y
        }

        val meanX = points.sumOf { it.first } / points.size
        val meanY = points.sumOf { it.second } / points.size
        var covariance = 0.0
        var variance = 0.0
        points.forEach { (x, y) ->
            val centeredX = x - meanX
            covariance += centeredX * (y - meanY)
            variance += centeredX * centeredX
        }
        if (variance <= 0.0) return null

        val scale = covariance / variance
        if (!scale.isFinite() || scale !in minimumClockScale..maximumClockScale) return null

        val interceptFromFirst = meanY - scale * meanX
        var maximumResidual = 0.0
        points.forEach { (x, y) ->
            val residual = abs(y - (interceptFromFirst + scale * x))
            if (residual > maximumResidual) maximumResidual = residual
        }
        if (maximumResidual > maximumResidualNs.toDouble()) return null

        return ClockModel(
            anchorImageTimestampNs = first.imageTimestampNs,
            presentationTimeAtAnchorNs =
                first.presentationTimestampNs.toDouble() + interceptFromFirst,
            scale = scale,
            maximumResidualNs = maximumResidual
        )
    }

    companion object {
        const val DEFAULT_REQUIRED_STABLE_SAMPLES = 5
        const val DEFAULT_MAXIMUM_RESIDUAL_NS = 1_000_000L
        const val DEFAULT_MINIMUM_CLOCK_SCALE = 0.05
        const val DEFAULT_MAXIMUM_CLOCK_SCALE = 20.0
        private const val NANOS_PER_MICROSECOND = 1_000L
    }
}
