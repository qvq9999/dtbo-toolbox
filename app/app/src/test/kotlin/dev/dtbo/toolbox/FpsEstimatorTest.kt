package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FpsEstimatorTest {
    @Test
    fun steadyIntervalsGiveExpectedMedianAndRobustFps() {
        val hz60 = List(40) { 16_666_666L }
        val hz120 = List(40) { 8_333_333L }
        assertEquals(60.0f, FpsEstimator.medianFps(hz60), 0.05f)
        assertEquals(60.0f, FpsEstimator.robustFps(hz60), 0.05f)
        assertEquals(120.0f, FpsEstimator.earlyFps(hz120), 0.05f)
    }

    @Test
    fun robustFpsRejectsLongStallsAndEarlyPicksLowerBound() {
        val intervals = ArrayList<Long>()
        repeat(40) {
            intervals.add(if (it % 10 == 9) 40_000_000L else 8_333_333L)
        }
        val robust = FpsEstimator.robustFps(intervals)
        val median = FpsEstimator.medianFps(intervals)
        val early = FpsEstimator.earlyFps(intervals)
        assertEquals(120.0f, robust, 1.0f)
        assertTrue(early <= minOf(robust, median) + 0.01f)
        assertTrue(early > 110f)
    }

    @Test
    fun windowAverageAndCapBehaveLikeReferenceView() {
        assertEquals(120.0f, FpsEstimator.windowFps(120, 1_000_000_000L), 0.05f)
        assertEquals(-1f, FpsEstimator.windowFps(0, 1_000_000_000L), 0.01f)
        assertEquals(-1f, FpsEstimator.windowFps(50, 5_000_000_000L), 0.01f)
        assertEquals(122f, FpsEstimator.capped(138.5f, 120f), 0.01f)
        assertEquals(60f, FpsEstimator.capped(60f, 120f), 0.01f)
    }
}
