package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayPresentationTest {
    private fun mode(id: Int, hz: Float, w: Int = 1264, h: Int = 2780) =
        DisplayModeOption(id, w, h, hz)

    @Test fun emptyAndSingleModeDisplays() {
        assertTrue(groupDisplayModes(emptyList(), -1).isEmpty())
        val single = mode(2, 60f)
        assertEquals(listOf(single), groupDisplayModes(listOf(single), -1).single().options)
    }

    @Test fun eachResolutionRetainsItsOwnRatesAndSystemIds() {
        val rows = listOf(mode(3, 60f), mode(7, 120f, 1080, 2376), mode(2, 120f), mode(5, 59.94f))
        val groups = groupDisplayModes(rows, 7)
        assertEquals(listOf(1264, 1080), groups.map { it.width })
        assertEquals(listOf(2, 3, 5), groups.first().options.map { it.modeId })
        assertEquals(rows[1], groups.last().options.single())
        assertEquals("59.94Hz", formatRefreshRate(rows.last().refreshRate))
    }

    @Test fun equivalentLabelsShowTheActiveModeEvenWhenReportedSecond() {
        val rows = listOf(mode(4, 120f), mode(8, 119.999f), mode(6, 90f))
        val visible = groupDisplayModes(rows, 8).single().options
        assertEquals(listOf(rows[1], rows[2]), visible)
        assertEquals(8, visible.first().modeId)
        assertEquals(rows[0], groupDisplayModes(rows, -1).single().options.first())
    }

    @Test fun sweepUsesElapsedTimeAcrossDifferentFrameRates() {
        for (rate in listOf(60, 90, 120, 144)) {
            val halfSecond = (rate / 2) * 1_000_000_000L / rate
            assertEquals(120f, sweepDegrees(halfSecond), 0.001f)
        }
        assertEquals(0f, sweepDegrees(1_500_000_000L), 0.001f)
        assertEquals(180f, sweepDegrees(15_000_750_000_000L), 0.001f)
    }
}
