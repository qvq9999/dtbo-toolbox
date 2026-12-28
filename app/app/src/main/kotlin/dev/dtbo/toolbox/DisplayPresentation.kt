package dev.dtbo.toolbox

internal data class DisplayModeGroup(val width: Int, val height: Int, val options: List<DisplayModeOption>)

internal fun displayRateLabel(hz: Float) = formatRefreshRate(hz).removeSuffix("Hz") + " Hz"

/** Collapse visually identical modes only within the same resolution. Keep the active ID for readback. */
internal fun groupDisplayModes(modes: List<DisplayModeOption>, currentId: Int): List<DisplayModeGroup> =
    modes.groupBy { it.width to it.height }
        .map { (resolution, options) ->
            val rows = options.groupBy { formatRefreshRate(it.refreshRate) }.values.map { sameRate ->
                sameRate.firstOrNull { it.modeId == currentId } ?: sameRate.first()
            }.sortedByDescending { it.refreshRate }
            DisplayModeGroup(resolution.first, resolution.second, rows)
        }
        .sortedByDescending { it.width.toLong() * it.height }

/** A constant angular speed makes differences in frame spacing visible at every display rate. */
internal fun sweepDegrees(elapsedNs: Long): Float {
    val periodNs = 1_500_000_000L
    return ((elapsedNs % periodNs) * 360.0 / periodNs).toFloat()
}
