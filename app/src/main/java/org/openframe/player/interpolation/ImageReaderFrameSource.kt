package org.openframe.player.interpolation

import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Diagnostic-only YUV_420_888 ImageReader source.
 *
 * The reader exposes a decoder-compatible Surface and delivers acquired images in FIFO
 * order on a dedicated HandlerThread. Each delivered image is a borrowed buffer lease:
 * the consumer must close it promptly. Holding maxImages images prevents the producer
 * from enqueueing more output and can stall the decoder.
 *
 * This source is not wired into ExoPlayer or the normal player. Its timestampNs is the
 * ImageReader timestamp, not yet a Media3 presentation timestamp. Use
 * ImageTimestampMapper only after establishing matched samples on the target device.
 */
@UnstableApi
class ImageReaderFrameSource(
    width: Int,
    height: Int,
    val maxImages: Int = DEFAULT_MAX_IMAGES,
    threadName: String = DEFAULT_THREAD_NAME,
    private val onFrameAvailable: (AcquiredImageFrame) -> Unit,
    private val onError: (Throwable) -> Unit = {}
) : AutoCloseable {
    private val lock = Any()
    private val reader: ImageReader
    private val handlerThread: HandlerThread
    private val handler: Handler
    private val nextBufferId = AtomicLong(1L)
    private val drainScheduled = AtomicBoolean(false)
    private val activeFrames = LinkedHashMap<Long, AcquiredImageFrame>()
    private var closed = false

    init {
        require(width > 0 && height > 0) { "Image dimensions must be positive" }
        require(maxImages in 2..16) { "maxImages must be between 2 and 16 for bounded acquisition" }

        reader = ImageReader.newInstance(
            width,
            height,
            ImageFormat.YUV_420_888,
            maxImages
        )
        handlerThread = HandlerThread(threadName).apply { start() }
        handler = Handler(handlerThread.looper)
        reader.setOnImageAvailableListener(::drainAvailableImages, handler)
    }

    /** Surface to configure as the decoder's output target in a diagnostic pipeline. */
    val surface: Surface
        get() = synchronized(lock) {
            check(!closed) { "ImageReader frame source is closed" }
            reader.surface
        }

    val isClosed: Boolean
        get() = synchronized(lock) { closed }

    val acquiredImageCount: Int
        get() = synchronized(lock) { activeFrames.size }

    private fun drainAvailableImages(source: ImageReader) {
        while (true) {
            val frame = acquireNext(source) ?: return
            try {
                onFrameAvailable(frame)
            } catch (error: Throwable) {
                try {
                    frame.close()
                } catch (releaseError: Throwable) {
                    if (releaseError !== error) error.addSuppressed(releaseError)
                }
                reportError(error)
            }
        }
    }

    private fun acquireNext(source: ImageReader): AcquiredImageFrame? {
        var failure: Throwable? = null
        val frame = synchronized(lock) {
            if (closed) return null

            val image = try {
                source.acquireNextImage()
            } catch (error: IllegalStateException) {
                failure = ImageReaderCapacityExceededException(maxImages, error)
                null
            } catch (error: RuntimeException) {
                failure = error
                null
            } ?: return@synchronized null

            val id = nextBufferId.getAndIncrement()
            val frame = try {
                AcquiredImageFrame(id, image) { releasedId ->
                    val shouldResume = synchronized(lock) {
                        activeFrames.remove(releasedId)
                        !closed
                    }
                    if (shouldResume) scheduleDrain()
                }
            } catch (error: Throwable) {
                image.close()
                throw error
            }
            frame.also { activeFrames[id] = it }
        }
        failure?.let(::reportError)
        return frame
    }

    /**
     * Re-attempts acquisition after an Image is closed. ImageReader documents that the
     * producer may stall while maxImages are acquired; it does not guarantee a fresh
     * availability callback merely because a consumer returned an Image. Coalesce close
     * notifications so a burst of released leases schedules one drain task.
     */
    private fun scheduleDrain() {
        if (isClosed || !drainScheduled.compareAndSet(false, true)) return
        val posted = handler.post {
            drainScheduled.set(false)
            if (!isClosed) drainAvailableImages(reader)
        }
        if (!posted) drainScheduled.set(false)
    }

    private fun reportError(error: Throwable) {
        try {
            onError(error)
        } catch (_: Throwable) {
            // Diagnostic observers must not crash ImageReader's callback thread.
        }
    }

    /**
     * Stops acquisition and closes every image still leased by a consumer.
     *
     * Consumers must stop reading an AcquiredImageFrame before closing the source.
     * This is a final safety net, not a substitute for closing each image promptly.
     */
    override fun close() {
        val framesToClose = synchronized(lock) {
            if (closed) return
            closed = true
            reader.setOnImageAvailableListener(null, null)
            activeFrames.values.toList().also { activeFrames.clear() }
        }

        var failure: Throwable? = null
        framesToClose.forEach { frame ->
            try {
                frame.close()
            } catch (error: Throwable) {
                if (failure == null) failure = error
                else if (failure !== error) failure!!.addSuppressed(error)
            }
        }
        try {
            reader.close()
        } catch (error: Throwable) {
            if (failure == null) failure = error
            else if (failure !== error) failure!!.addSuppressed(error)
        } finally {
            handlerThread.quitSafely()
        }
        failure?.let { throw it }
    }

    companion object {
        const val DEFAULT_MAX_IMAGES = 4
        const val DEFAULT_THREAD_NAME = "OpenFrame-ImageReader"
    }
}

/** One ImageReader image and its explicit decoder-borrowed lifetime. */
class AcquiredImageFrame internal constructor(
    override val bufferId: Long,
    image: Image,
    private val onReleased: (Long) -> Unit
) : FrameBufferLease, AutoCloseable {
    private val released = AtomicBoolean(false)
    private val imageReference = image

    /** Plane offsets/strides captured before the image is exposed to consumers. */
    internal val planeMetadata: List<FramePlane> =
        java.util.Collections.unmodifiableList(
            java.util.ArrayList(
                image.planes.map { plane ->
                    FramePlane(
                        offsetBytes = plane.buffer.position().toLong(),
                        rowStrideBytes = plane.rowStride,
                        pixelStrideBytes = plane.pixelStride
                    )
                }
            )
        )

    override val ownership: FrameBufferOwnership
        get() = FrameBufferOwnership.DECODER_BORROWED

    /** Raw producer timestamp. It must be correlated before being treated as media PTS. */
    val timestampNs: Long = image.timestamp

    val image: Image
        get() {
            check(!released.get()) { "Acquired image frame is already closed" }
            return imageReference
        }

    val isClosed: Boolean
        get() = released.get()

    override fun release() = close()

    override fun close() {
        if (!released.compareAndSet(false, true)) return
        try {
            imageReference.close()
        } finally {
            onReleased(bufferId)
        }
    }
}

class ImageReaderCapacityExceededException(
    val maxImages: Int,
    cause: Throwable
) : IllegalStateException(
    "ImageReader has $maxImages acquired images; close an image before acquiring more",
    cause
)
