package org.openframe.player.interpolation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTimingPlannerTest {
    @Test fun insertsMidpointForTwoTimesCadence() {
        assertEquals(listOf(15_000_000L), FrameTimingPlanner.intermediateTimestampsUs(10_000_000L, 20_000_000L, 2))
    }

    @Test fun insertsEvenlySpacedTimestampsForThreeTimesCadence() {
        assertEquals(listOf(13_333_333L, 16_666_666L), FrameTimingPlanner.intermediateTimestampsUs(10_000_000L, 20_000_000L, 3))
    }

    @Test fun returnsEmptyWhenIntervalCannotRepresentDistinctMicroseconds() {
        assertTrue(FrameTimingPlanner.intermediateTimestampsUs(100L, 101L, 2).isEmpty())
    }

    @Test fun handlesLargeTimestampIntervalsWithoutMultiplicationOverflow() {
        assertEquals(listOf(4_611_686_018_427_387_903L), FrameTimingPlanner.intermediateTimestampsUs(0L, Long.MAX_VALUE, 2))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsNonIncreasingTimes() {
        FrameTimingPlanner.intermediateTimestampsUs(100L, 100L, 2)
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsUnsupportedFactor() {
        FrameTimingPlanner.intermediateTimestampsUs(100L, 200L, 9)
    }
}
