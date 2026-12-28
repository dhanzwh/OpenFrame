package org.openframe.player.interpolation

/**
 * A frame lease that supports multiple independent consumers.
 *
 * Each retained lease token must be released exactly once by its owner. The shared
 * resource callback runs once, after the final token is released.
 */
interface RetainableFrameBufferLease : FrameBufferLease {
    fun retain(): RetainableFrameBufferLease
}

/**
 * Reference-counted lease factory for pipeline-managed resources.
 *
 * The supplied callback is responsible for returning/freeing the resource and must
 * not be called until every retained lease token has been released.
 */
class SharedFrameBufferLease private constructor(
    private val state: SharedState,
    private val tokenId: Long
) : RetainableFrameBufferLease {
    override val bufferId: Long
        get() = state.bufferId

    override val ownership: FrameBufferOwnership
        get() = state.ownership

    override fun retain(): RetainableFrameBufferLease = state.retain(tokenId)

    override fun release() {
        state.release(tokenId)
    }

    private class SharedState(
        val bufferId: Long,
        val ownership: FrameBufferOwnership,
        private val onFinalRelease: () -> Unit
    ) {
        private val activeTokens = mutableSetOf(0L)
        private var nextTokenId = 1L
        private var disposed = false

        @Synchronized
        fun retain(fromToken: Long): SharedFrameBufferLease {
            check(!disposed && fromToken in activeTokens) {
                "Cannot retain a released frame buffer lease"
            }
            check(nextTokenId != Long.MAX_VALUE) { "Lease token id exhausted" }
            val token = nextTokenId++
            activeTokens.add(token)
            return SharedFrameBufferLease(this, token)
        }

        fun release(token: Long) {
            val shouldReleaseResource = synchronized(this) {
                if (!activeTokens.remove(token)) return
                if (activeTokens.isEmpty() && !disposed) {
                    disposed = true
                    true
                } else {
                    false
                }
            }
            if (shouldReleaseResource) onFinalRelease()
        }
    }

    companion object {
        fun create(
            bufferId: Long,
            ownership: FrameBufferOwnership,
            onFinalRelease: () -> Unit
        ): SharedFrameBufferLease {
            require(bufferId >= 0L) { "bufferId must not be negative" }
            return SharedFrameBufferLease(
                SharedState(bufferId, ownership, onFinalRelease),
                0L
            )
        }
    }
}
