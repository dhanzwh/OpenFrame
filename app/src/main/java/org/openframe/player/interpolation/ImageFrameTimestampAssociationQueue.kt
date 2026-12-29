package org.openframe.player.interpolation

import java.util.ArrayDeque

/**
 * Bounded FIFO that pairs frames released to an ImageReader surface with Images
 * acquired from that surface.
 *
 * The caller reserves a presentation timestamp immediately before invoking the matching
 * VideoFrameHandler.render(). ImageReader callbacks arrive asynchronously and consume
 * these timestamps in producer order. A full queue rejects the reservation so the sink
 * can choose a safe skip/bypass policy rather than silently mis-pairing later images.
 *
 * Pairing is by FIFO order only. Hardware tests must prove that the decoder/driver does
 * not drop or reorder buffers on this path. The associated Image timestamp is then
 * passed to ImageTimestampMapper using the paired Media3 PTS.
 */
class ImageFrameTimestampAssociationQueue(
    val capacity: Int,
    private val timestampMapper: ImageTimestampMapper
) {
    private val lock = Any()
    private val pendingPresentationTimesUs = ArrayDeque<Long>()
    private var lastReservedPresentationTimeUs: Long? = null

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    val size: Int
        get() = synchronized(lock) { pendingPresentationTimesUs.size }

    val isCalibrated: Boolean
        get() = synchronized(lock) { timestampMapper.isCalibrated }

    /**
     * Reserves one output frame before calling its VideoFrameHandler.render().
     * Equal PTS values are permitted; regressions are rejected.
     */
    fun reserveForRenderedFrame(presentationTimeUs: Long): ImageFrameReservationResult =
        synchronized(lock) {
            require(presentationTimeUs >= 0L) { "Presentation timestamp must not be negative" }
            if (pendingPresentationTimesUs.size >= capacity) {
                return@synchronized ImageFrameReservationResult.RejectedFull
            }
            val previous = lastReservedPresentationTimeUs
            if (previous != null && presentationTimeUs < previous) {
                return@synchronized ImageFrameReservationResult.RejectedNonMonotonic
            }

            pendingPresentationTimesUs.addLast(presentationTimeUs)
            lastReservedPresentationTimeUs = presentationTimeUs
            ImageFrameReservationResult.Accepted
        }

    /**
     * Pairs the oldest reserved PTS with the next acquired Image timestamp.
     * Unmatched images are never fed into the clock calibration.
     */
    fun associateImage(imageTimestampNs: Long): ImageFrameAssociationResult = synchronized(lock) {
        require(imageTimestampNs >= 0L) { "Image timestamp must not be negative" }
        if (pendingPresentationTimesUs.isEmpty()) {
            return@synchronized ImageFrameAssociationResult.UnmatchedImage
        }

        val presentationTimeUs = pendingPresentationTimesUs.removeFirst()
        val calibratedBefore = timestampMapper.isCalibrated
        val calibratedAfter = timestampMapper.observeMatchedSample(
            imageTimestampNs = imageTimestampNs,
            presentationTimeUs = presentationTimeUs
        )
        val mappedPresentationTimeUs = timestampMapper.toPresentationTimeUs(imageTimestampNs)

        ImageFrameAssociationResult.Matched(
            presentationTimeUs = presentationTimeUs,
            imageTimestampNs = imageTimestampNs,
            mappedPresentationTimeUs = mappedPresentationTimeUs,
            isCalibrated = calibratedAfter,
            calibrationWasReset = calibratedBefore && !calibratedAfter
        )
    }

    /**
     * Clears pending associations and clock calibration. Call on seek, flush,
     * stream replacement, surface recreation or a known timestamp discontinuity.
     */
    fun reset() {
        synchronized(lock) {
            pendingPresentationTimesUs.clear()
            lastReservedPresentationTimeUs = null
            timestampMapper.reset()
        }
    }
}

sealed interface ImageFrameReservationResult {
    data object Accepted : ImageFrameReservationResult
    data object RejectedFull : ImageFrameReservationResult
    data object RejectedNonMonotonic : ImageFrameReservationResult
}

sealed interface ImageFrameAssociationResult {
    data object UnmatchedImage : ImageFrameAssociationResult

    data class Matched(
        val presentationTimeUs: Long,
        val imageTimestampNs: Long,
        val mappedPresentationTimeUs: Long?,
        val isCalibrated: Boolean,
        val calibrationWasReset: Boolean
    ) : ImageFrameAssociationResult
}
