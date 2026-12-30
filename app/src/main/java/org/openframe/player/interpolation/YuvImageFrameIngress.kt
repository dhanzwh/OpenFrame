package org.openframe.player.interpolation

/**
 * Media3-derived metadata needed to describe the displayed geometry of an acquired YUV
 * image. Values must come from the matching input Format; this bridge never guesses them.
 */
data class YuvImageFormatMetadata(
    val displayWidth: Int,
    val displayHeight: Int,
    val rotationDegrees: Int = 0,
    val colorInfo: FrameColorInfo = FrameColorInfo()
) {
    init {
        require(displayWidth > 0 && displayHeight > 0)
        require(rotationDegrees == 0 || rotationDegrees == 90 || rotationDegrees == 180 || rotationDegrees == 270) {
            "rotationDegrees must be one of 0, 90, 180 or 270"
        }
    }
}

fun interface YuvImageFormatMetadataProvider {
    /**
     * Called on the ImageReader callback thread while ingress ordering is serialized.
     * Implementations must be fast and thread-safe, and must not update UI directly.
     */
    fun metadataFor(presentationTimeUs: Long): YuvImageFormatMetadata?
}

/**
 * Connects acquired ImageReader images to the platform-neutral decoded-frame queue.
 *
 * Ownership rule:
 * - Unmatched images, missing metadata, rejected offers and pre-queue failures are closed
 *   by this ingress.
 * - Accepted offers transfer the AcquiredImageFrame lease to BoundedFrameQueue.
 * - If DROP_OLDEST accepts the new frame but release of the evicted frame fails,
 *   FrameQueueEvictionReleaseException is translated to an accepted-with-warning result;
 *   the incoming frame remains queue-owned and MUST NOT be closed here.
 *
 * This component still needs a real renderer to reserve each PTS immediately before the
 * matching VideoFrameHandler.render() call. It does not itself connect MediaCodec to the
 * ImageReader surface.
 */
class YuvImageFrameIngress(
    private val associations: ImageFrameTimestampAssociationQueue,
    private val frameQueue: BoundedFrameQueue,
    private val metadataProvider: YuvImageFormatMetadataProvider
) {
    private val lock = Any()

    /** Reserve a frame's PTS immediately before the matching VideoFrameHandler.render(). */
    fun reserveForRenderedFrame(presentationTimeUs: Long): ImageFrameReservationResult =
        synchronized(lock) { associations.reserveForRenderedFrame(presentationTimeUs) }

    /**
     * Consumes an acquired ImageReader frame on every path. The matching PTS comes from
     * the FIFO reservation; the affine clock mapping is retained as diagnostic evidence.
     */
    fun onImage(frame: AcquiredImageFrame): YuvImageIngressResult = synchronized(lock) {
        val association = try {
            associations.associateImage(frame.timestampNs)
        } catch (error: Throwable) {
            return failAndRelease(frame, error)
        }

        if (association !is ImageFrameAssociationResult.Matched) {
            return releaseAndReturn(frame, YuvImageIngressResult.UnmatchedImage)
        }

        val metadata = try {
            metadataProvider.metadataFor(association.presentationTimeUs)
        } catch (error: Throwable) {
            return failAndRelease(frame, error)
        } ?: return releaseAndReturn(frame, YuvImageIngressResult.MissingFormatMetadata)

        val descriptor = try {
            Yuv420FrameDescriptorFactory.fromImage(
                frame = frame,
                presentationTimeUs = association.presentationTimeUs,
                displayWidth = metadata.displayWidth,
                displayHeight = metadata.displayHeight,
                rotationDegrees = metadata.rotationDegrees,
                colorInfo = metadata.colorInfo
            )
        } catch (error: Throwable) {
            return failAndRelease(frame, error)
        }

        offerMatchedFrameLocked(
            frame = LeasedFrame(descriptor, frame),
            imageTimestampNs = association.imageTimestampNs,
            mappedPresentationTimeUs = association.mappedPresentationTimeUs
        )
    }

    /**
     * Offers an already matched leased frame. Internal visibility keeps ownership
     * behavior directly testable without constructing Android Image objects in JVM tests.
     */
    internal fun offerMatchedFrame(
        frame: LeasedFrame,
        imageTimestampNs: Long? = null,
        mappedPresentationTimeUs: Long? = null
    ): YuvImageIngressResult = synchronized(lock) {
        offerMatchedFrameLocked(frame, imageTimestampNs, mappedPresentationTimeUs)
    }

    private fun offerMatchedFrameLocked(
        frame: LeasedFrame,
        imageTimestampNs: Long?,
        mappedPresentationTimeUs: Long?
    ): YuvImageIngressResult {
        return try {
            when (val result = frameQueue.offer(frame)) {
                FrameQueueOfferResult.Accepted ->
                    YuvImageIngressResult.Enqueued(
                        presentationTimeUs = frame.descriptor.presentationTimeUs,
                        imageTimestampNs = imageTimestampNs,
                        mappedPresentationTimeUs = mappedPresentationTimeUs
                    )

                is FrameQueueOfferResult.AcceptedAfterDropping ->
                    YuvImageIngressResult.EnqueuedAfterDropping(
                        presentationTimeUs = frame.descriptor.presentationTimeUs,
                        droppedPresentationTimeUs = result.droppedPresentationTimeUs,
                        imageTimestampNs = imageTimestampNs,
                        mappedPresentationTimeUs = mappedPresentationTimeUs
                    )

                FrameQueueOfferResult.RejectedFull ->
                    releaseAndReturn(frame.bufferLease, YuvImageIngressResult.RejectedFull)

                FrameQueueOfferResult.RejectedClosed ->
                    releaseAndReturn(frame.bufferLease, YuvImageIngressResult.RejectedClosed)

                FrameQueueOfferResult.RejectedNonMonotonic ->
                    releaseAndReturn(
                        frame.bufferLease,
                        YuvImageIngressResult.RejectedNonMonotonic
                    )
            }
        } catch (error: FrameQueueEvictionReleaseException) {
            // Queue.offer has already committed the incoming frame. Ownership stays with it.
            YuvImageIngressResult.EnqueuedWithEvictionReleaseFailure(
                presentationTimeUs = error.acceptedPresentationTimeUs,
                droppedPresentationTimeUs = error.droppedPresentationTimeUs,
                cause = error.cause ?: error,
                imageTimestampNs = imageTimestampNs,
                mappedPresentationTimeUs = mappedPresentationTimeUs
            )
        } catch (error: Throwable) {
            // Other offer failures happen before the queue can transfer ownership.
            failAndRelease(frame.bufferLease, error)
        }
    }

    /** Clears pending associations and releases queued image leases after a discontinuity. */
    fun reset() = synchronized(lock) {
        associations.reset()
        frameQueue.clear(resetTimestamp = true)
    }

    private fun failAndRelease(
        lease: FrameBufferLease,
        error: Throwable
    ): YuvImageIngressResult {
        try {
            lease.release()
        } catch (releaseError: Throwable) {
            if (releaseError !== error) error.addSuppressed(releaseError)
        }
        if (error !is Exception) throw error
        return YuvImageIngressResult.Failed(error)
    }

    private fun releaseAndReturn(
        lease: FrameBufferLease,
        result: YuvImageIngressResult
    ): YuvImageIngressResult {
        return try {
            lease.release()
            result
        } catch (error: Throwable) {
            if (error !is Exception) throw error
            YuvImageIngressResult.Failed(error)
        }
    }
}

sealed interface YuvImageIngressResult {
    data object UnmatchedImage : YuvImageIngressResult
    data object MissingFormatMetadata : YuvImageIngressResult
    data object RejectedFull : YuvImageIngressResult
    data object RejectedClosed : YuvImageIngressResult
    data object RejectedNonMonotonic : YuvImageIngressResult

    data class Enqueued(
        val presentationTimeUs: Long,
        val imageTimestampNs: Long?,
        val mappedPresentationTimeUs: Long?
    ) : YuvImageIngressResult

    data class EnqueuedAfterDropping(
        val presentationTimeUs: Long,
        val droppedPresentationTimeUs: Long,
        val imageTimestampNs: Long?,
        val mappedPresentationTimeUs: Long?
    ) : YuvImageIngressResult

    data class EnqueuedWithEvictionReleaseFailure(
        val presentationTimeUs: Long,
        val droppedPresentationTimeUs: Long,
        val cause: Throwable,
        val imageTimestampNs: Long?,
        val mappedPresentationTimeUs: Long?
    ) : YuvImageIngressResult

    data class Failed(val cause: Throwable) : YuvImageIngressResult
}
