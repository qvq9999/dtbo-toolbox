package dev.dtbo.toolbox

import kotlin.math.roundToInt

internal object FpsEstimator {
    private fun round1(v: Double): Float = (kotlin.math.round(v * 10.0) / 10.0).toFloat()

    fun medianFps(intervalsNs: List<Long>): Float {
        val sorted = intervalsNs.filter { it > 0L }.sorted()
        if (sorted.size < 2) return -1f
        val mid = sorted.size / 2
        val med = if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
        return if (med <= 0.0) -1f else round1(1e9 / med)
    }

    fun robustFps(intervalsNs: List<Long>): Float {
        val valid = intervalsNs.filter { it > 0L }
        if (valid.size < 3) return -1f
        val sorted = valid.sorted()
        val med = sorted[sorted.size / 2].toDouble()
        val maxDt = med * 2.5
        var sum = 0L
        var count = 0
        for (d in valid) {
            if (d <= maxDt) {
                sum += d
                count++
            }
        }
        return if (count == 0 || sum <= 0L) -1f else round1(count * 1e9 / sum.toDouble())
    }

    fun earlyFps(intervalsNs: List<Long>): Float {
        val r = robustFps(intervalsNs)
        val m = medianFps(intervalsNs)
        return if (r > 0f && m > 0f) minOf(r, m) else maxOf(r, m)
    }

    fun windowFps(intervalCount: Int, durationNs: Long): Float {
        if (intervalCount < 3 || durationNs < 500_000_000L || durationNs > 3_000_000_000L) return -1f
        return round1(intervalCount * 1e9 / durationNs.toDouble())
    }

    fun capped(fps: Float, modeHz: Float): Float {
        if (fps <= 0f || modeHz <= 0f) return fps
        return minOf(fps, modeHz.roundToInt() + 2f)
    }
}
