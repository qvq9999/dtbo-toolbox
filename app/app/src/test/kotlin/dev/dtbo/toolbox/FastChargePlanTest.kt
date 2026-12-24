package dev.dtbo.toolbox

import dev.dtbo.core.Change
import dev.dtbo.core.DisplayEditor
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.FastChargeEditor
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.PowerEditor
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wires the generated endpoint catalog into Engine.buildPlan and checks plan isolation. */
class FastChargePlanTest {
    private val realFile = File("../../analysis/device/real-dtbo-a.img")
    private val oldFile = File("../../dtbo700.img")
    private val panel = "AB849 P1 A0022"
    private val battery = "silicon_p_x24"

    private fun base(): LoadedImage? =
        if (realFile.isFile) Engine.loadFromBytes("real-dtbo-a.img", realFile.readBytes()) else null

    @Test
    fun maxedConfigAppliesExactCoreSequenceWithoutTouchingOtherEntries() {
        val img = base() ?: return
        val plan = Engine.buildPlan(
            img, 2, false, PowerEditor.PRODUCT_TARGET_MV, 175, panel, battery, FastChargeConfig.maxed(),
        )
        assertTrue(plan.changes.isNotEmpty())
        val expected = FdtBlob.parse(img.image.entries[2].dtBytes)
        val expectedChanges = ArrayList<Change>()
        FastChargeEditor.apply(expected, FastChargeConfig.maxed(), expectedChanges)
        PowerEditor.setShutdownVoltage(expected, PowerEditor.PRODUCT_TARGET_MV, expectedChanges, battery)
        DisplayEditor.overclock(expected, panel, 175, expectedChanges, autoDiscover = true)
        val actual = Engine.loadFromBytes("patched.img", plan.patchedDtbo)
        assertEquals(img.image.entries.size, actual.image.entries.size)
        assertArrayEquals("selected entry must match exact core endpoint sequence", expected.serialize(), actual.image.entries[2].dtBytes)
        for (i in img.image.entries.indices) if (i != 2) {
            assertArrayEquals("entry #$i must stay byte-identical", img.image.entries[i].dtBytes, actual.image.entries[i].dtBytes)
        }
    }

    @Test
    fun partialCustomValueChangesOnlyItsOwnedFields() {
        val img = base() ?: return
        val cfg = FastChargeConfig(mapOf("w_pd_icl" to 1))
        val plan = Engine.buildPlan(img, 2, false, null, 0, panel, battery, cfg)
        assertEquals(1, plan.changes.size)
        assertEquals("level:w_pd_icl", plan.changes[0].property)
        val out = Engine.loadFromBytes("partial.img", plan.patchedDtbo)
        val wired = out.image.entries[2].dtBytes
        assertTrue("partial wired level must differ from stock", !wired.contentEquals(img.image.entries[2].dtBytes))
        for (i in img.image.entries.indices) if (i != 2) {
            assertArrayEquals("entry #$i must stay byte-identical", img.image.entries[i].dtBytes, out.image.entries[i].dtBytes)
        }
    }

    @Test
    fun outOfRangeFastChargeValueRejectsPlan() {
        val img = base() ?: return
        val rejected = runCatching {
            Engine.buildPlan(img, 2, false, null, 0, panel, battery, FastChargeConfig(mapOf("w_pd_icl" to 99)))
        }
        assertTrue(rejected.isFailure)
    }

    @Test
    fun refreshOptionsAreRefusedForNonProductPanel() {
        val img = base() ?: return
        val official = Engine.buildPlan(img, 2, false, null, 120, panel, battery)
        assertTrue("120Hz must keep official stock timings", official.changes.isEmpty())
        val extended = Engine.buildPlan(img, 2, false, null, 175, panel, battery)
        assertTrue(extended.changes.any { it.property == "product_timing_set" })
        if (oldFile.isFile) {
            val old = Engine.loadFromBytes("old.img", oldFile.readBytes())
            val legacy = Engine.buildPlan(old, 2, false, null, 175, null, null)
            assertTrue("AA613 panels are no longer adapted for display overclock", legacy.changes.isEmpty())
        }
    }
}
