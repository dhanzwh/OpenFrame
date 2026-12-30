package org.openframe.player.interpolation

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class ImageReaderFrameSourceLifecycleTest {

    @Test
    fun createsValidYuvDecoderSurfaceAndClosesCleanly() {
        val errors = CopyOnWriteArrayList<Throwable>()
        val source = ImageReaderFrameSource(
            width = 64,
            height = 64,
            maxImages = 2,
            onFrameAvailable = { frame -> frame.close() },
            onError = errors::add
        )

        try {
            assertTrue(source.surface.isValid)
            assertFalse(source.isClosed)
            assertEquals(0, source.acquiredImageCount)
        } finally {
            source.close()
        }

        assertTrue(source.isClosed)
        assertEquals(0, source.acquiredImageCount)
        assertTrue(errors.isEmpty())
        assertThrows(IllegalStateException::class.java) {
            source.surface
        }
        source.close()
        assertTrue(source.isClosed)
    }
}
