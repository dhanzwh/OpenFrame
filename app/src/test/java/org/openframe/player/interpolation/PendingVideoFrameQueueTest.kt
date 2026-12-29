package org.openframe.player.interpolation

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class PendingVideoFrameQueueTest {
    private class RecordingHandler(
        private val events: MutableList<String>,
        private val name: String
    ) : VideoSink.VideoFrameHandler {
        override fun render(renderTimestampNs: Long) {
            events += "render:$name:$renderTimestampNs"
        }

        override fun skip() {
            events += "skip:$name"
        }
    }

    @Test
    fun rendersAndSkipsInInputOrder() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 3)

        assertEquals(
            PendingVideoFrameOfferResult.Accepted,
            queue.offer(10L, RecordingHandler(events, "a"))
        )
        assertEquals(
            PendingVideoFrameOfferResult.Accepted,
            queue.offer(20L, RecordingHandler(events, "b"))
        )
        assertEquals(10L, queue.renderNext(100L))
        assertEquals(20L, queue.skipNext())
        assertEquals(
            listOf("render:a:100", "skip:b"),
            events
        )
        assertNull(queue.renderNext(200L))
        assertEquals(0, queue.size)
    }

    @Test
    fun exposesNextFrameMetadataWithoutConsumingIt() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)

        queue.offer(10L, RecordingHandler(events, "first"))
        queue.offer(20L, RecordingHandler(events, "last"), isLastFrame = true)

        assertEquals(PendingVideoFrameInfo(10L, false), queue.nextFrame)
        assertEquals(10L, queue.skipNext())
        assertEquals(PendingVideoFrameInfo(20L, true), queue.nextFrame)
        assertEquals(listOf("skip:first"), events)
    }

    @Test
    fun acceptsEqualTimestampsWithoutReorderingHandlers() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)

        assertEquals(
            PendingVideoFrameOfferResult.Accepted,
            queue.offer(10L, RecordingHandler(events, "first"))
        )
        assertEquals(
            PendingVideoFrameOfferResult.Accepted,
            queue.offer(10L, RecordingHandler(events, "second"))
        )

        queue.skipNext()
        queue.skipNext()

        assertEquals(listOf("skip:first", "skip:second"), events)
    }

    @Test
    fun rejectedOffersLeaveHandlerOwnershipWithCaller() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 1)
        val full = RecordingHandler(events, "full")
        val regressed = RecordingHandler(events, "regressed")

        queue.offer(20L, RecordingHandler(events, "kept"))
        assertEquals(
            PendingVideoFrameOfferResult.RejectedFull,
            queue.offer(30L, full)
        )
        assertEquals(
            PendingVideoFrameOfferResult.RejectedNonMonotonic,
            queue.offer(19L, regressed)
        )

        assertEquals(1, queue.size)
        assertEquals(emptyList<String>(), events)
        full.skip()
        regressed.skip()
        assertEquals(listOf("skip:full", "skip:regressed"), events)
        assertEquals(20L, queue.skipNext())
        assertEquals(listOf("skip:full", "skip:regressed", "skip:kept"), events)
    }

    @Test
    fun flushSkipsPendingFramesAndCanResetTimestampOrdering() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)

        queue.offer(100L, RecordingHandler(events, "old"))
        queue.flush()
        assertEquals(
            PendingVideoFrameOfferResult.RejectedNonMonotonic,
            queue.offer(90L, RecordingHandler(events, "before-reset"))
        )

        queue.flush(resetTimestamp = true)
        assertEquals(
            PendingVideoFrameOfferResult.Accepted,
            queue.offer(90L, RecordingHandler(events, "after-reset"))
        )
        queue.flush(resetTimestamp = true)

        assertEquals(listOf("skip:old", "skip:after-reset"), events)
        assertEquals(0, queue.size)
    }

    @Test
    fun discardAllDropsCallbackReferencesWithoutCallingThem() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)

        queue.offer(10L, RecordingHandler(events, "first"))
        queue.offer(20L, RecordingHandler(events, "second"))

        assertEquals(2, queue.discardAll())
        assertEquals(0, queue.size)
        assertEquals(emptyList<String>(), events)
        assertEquals(
            PendingVideoFrameOfferResult.Accepted,
            queue.offer(1L, RecordingHandler(events, "after-reset"))
        )
    }

    @Test
    fun closeSkipsPendingFramesAndRejectsFutureOffersWithoutTakingOwnership() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)
        val late = RecordingHandler(events, "late")

        queue.offer(1L, RecordingHandler(events, "pending"))
        queue.close()
        queue.close()

        assertTrue(queue.isClosed)
        assertEquals(0, queue.size)
        assertEquals(
            PendingVideoFrameOfferResult.RejectedClosed,
            queue.offer(2L, late)
        )
        assertEquals(listOf("skip:pending"), events)
        late.skip()
        assertEquals(listOf("skip:pending", "skip:late"), events)
    }

    @Test
    fun renderCallbackFailureDoesNotPutTheFrameBackInTheQueue() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)
        val throwing = object : VideoSink.VideoFrameHandler {
            override fun render(renderTimestampNs: Long) {
                events += "render:throwing"
                throw IllegalStateException("synthetic render failure")
            }

            override fun skip() {
                events += "skip:throwing"
            }
        }

        queue.offer(10L, throwing)
        queue.offer(20L, RecordingHandler(events, "next"))

        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            queue.renderNext(100L)
        }

        assertEquals(1, queue.size)
        assertEquals(20L, queue.skipNext())
        assertEquals(listOf("render:throwing", "skip:next"), events)
    }

    @Test
    fun closeAndDiscardDoesNotInvokeHandlersAfterRendererTeardown() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)

        queue.offer(10L, RecordingHandler(events, "pending"))
        assertEquals(1, queue.closeAndDiscard())
        assertEquals(0, queue.closeAndDiscard())
        assertTrue(queue.isClosed)
        assertEquals(emptyList<String>(), events)
        assertEquals(
            PendingVideoFrameOfferResult.RejectedClosed,
            queue.offer(20L, RecordingHandler(events, "after-close"))
        )
    }

    @Test
    fun closeRemainsClosedWhenASkipCallbackThrows() {
        val events = mutableListOf<String>()
        val queue = PendingVideoFrameQueue(capacity = 2)
        val throwing = object : VideoSink.VideoFrameHandler {
            override fun render(renderTimestampNs: Long) = Unit
            override fun skip() {
                events += "throw"
                throw IllegalStateException("test callback failure")
            }
        }

        queue.offer(1L, throwing)
        queue.offer(2L, RecordingHandler(events, "still-skipped"))

        try {
            queue.close()
        } catch (_: IllegalStateException) {
            // The queue must still attempt to consume the remaining handlers.
        }

        assertTrue(queue.isClosed)
        assertEquals(listOf("throw", "skip:still-skipped"), events)
        assertFalse(queue.size > 0)
    }
}
