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
    private val productFile = File("../../dtbo_c17第三方成品_.img")
    private val panel = "AB849 P1 A0022"
    private val battery = "silicon_p_x24"

    private fun base(): LoadedImage {
        org.junit.Assume.assumeTrue("Missing c17 fixture", realFile.isFile)
        return Engine.loadFromBytes("real-dtbo-a.img", realFile.readBytes())
    }

    @Test
    fun maxedConfigAppliesExactCoreSequenceWithoutTouchingOtherEntries() {
        val img = base()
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
        val img = base()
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
        val img = base()
        val rejected = runCatching {
            Engine.buildPlan(img, 2, false, null, 0, panel, battery, FastChargeConfig(mapOf("w_pd_icl" to 99)))
        }
        assertTrue(rejected.isFailure)
    }

    @Test
    fun supportedPanelAcceptsExtendedRefresh() {
        val img = base()
        val official = Engine.buildPlan(img, 2, false, null, 120, panel, battery)
        assertTrue("120Hz must keep official stock timings", official.changes.isEmpty())
        val extended = Engine.buildPlan(img, 2, false, null, 175, panel, battery)
        assertTrue(extended.changes.any { it.property == "product_timing_set" })
    }

    @Test
    fun refreshOptionsAreRefusedForNonProductPanel() {
        org.junit.Assume.assumeTrue("Missing optional dtbo700.img", oldFile.isFile)
        val old = Engine.loadFromBytes("old.img", oldFile.readBytes())
        val legacy = Engine.buildPlan(old, 2, false, null, 175, null, null)
        assertTrue("AA613 panels are no longer adapted for display overclock", legacy.changes.isEmpty())
    }

    @Test
    fun importedFinishedImageStateIsDetectedAndNeedsNoChanges() {
        org.junit.Assume.assumeTrue("Missing fixture: ${productFile.name}", productFile.isFile)
        val img = Engine.loadFromBytes("finished.img", productFile.readBytes())
        val blob = Engine.inspectEntry(img, 2)
        val fc = FastChargeEditor.detectConfig(blob)
        assertEquals(FastChargeEditor.controls.size, fc.values.size)
        assertTrue(fc.values.values.all { it == FastChargeEditor.MAX_LEVEL })
        assertEquals(FastChargeEditor.toggles.size, fc.toggles.size)
        assertEquals(175, DisplayEditor.currentRefreshHz(blob, DisplayEditor.PANEL_AB849_A0022))
        val plan = Engine.buildPlan(img, 2, false, null, 175, panel, battery, fc)
        assertEquals(0, plan.changes.size)
    }

    @Test
    fun loweringALevelOnFinishedImageProducesARealEdit() {
        org.junit.Assume.assumeTrue("Missing fixture: ${productFile.name}", productFile.isFile)
        val img = Engine.loadFromBytes("finished.img", productFile.readBytes())
        val baseline = FastChargeEditor.detectConfig(Engine.inspectEntry(img, 2))
        val edited = baseline.copy(values = baseline.values + ("w_pd_icl" to 2))
        val plan = Engine.buildPlan(img, 2, false, null, 175, panel, battery, edited)
        assertEquals(listOf("level:w_pd_icl"), plan.changes.map { it.property })
        assertEquals("高档", plan.changes[0].oldValue)
        assertTrue(plan.changes[0].newValue.startsWith("中档"))
        val out = Engine.loadFromBytes("edited-finished.img", plan.patchedDtbo)
        val blob = FdtBlob.parse(out.image.entries[2].dtBytes)
        val pd = FastChargeEditor.controls.first { it.id == "w_pd_icl" }
        assertEquals(2, FastChargeEditor.currentLevel(blob, pd))
        for (c in FastChargeEditor.controls) if (c.id != "w_pd_icl") {
            assertEquals(c.id, FastChargeEditor.MAX_LEVEL, FastChargeEditor.currentLevel(blob, c))
        }
        for (i in img.image.entries.indices) if (i != 2) {
            assertArrayEquals("entry #$i must stay byte-identical", img.image.entries[i].dtBytes, out.image.entries[i].dtBytes)
        }
    }

    @Test
    fun selectingDefaultOnFinishedImageRestoresStockRefreshTimings() {
        org.junit.Assume.assumeTrue("Missing fixture: ${productFile.name}", productFile.isFile)
        val img = Engine.loadFromBytes("finished.img", productFile.readBytes())
        val before = Engine.inspectEntry(img, 2)
        assertEquals(175, DisplayEditor.currentRefreshHz(before, DisplayEditor.PANEL_AB849_A0022))
        val plan = Engine.buildPlan(img, 2, false, null, 0, panel, battery, null)
        assertTrue("default must produce a real timing restore edit", plan.changes.any { it.property == "default_timing_set" })
        assertTrue(plan.changes.any { it.property == "oplus,panel_backlight_check_disable" })
        val out = Engine.loadFromBytes("restored.img", plan.patchedDtbo)
        val after = FdtBlob.parse(out.image.entries[2].dtBytes)
        assertEquals(0, DisplayEditor.currentRefreshHz(after, DisplayEditor.PANEL_AB849_A0022))
        val main = DisplayEditor.activePanel(after, DisplayEditor.PANEL_AB849_A0022)!!
        assertEquals(
            listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@oa_fhd_120"),
            main.child("qcom,mdss-dsi-display-timings")!!.children.map { it.name },
        )
        for (i in img.image.entries.indices) if (i != 2) {
            assertArrayEquals("entry #$i must stay byte-identical", img.image.entries[i].dtBytes, out.image.entries[i].dtBytes)
        }
        // On a stock image the same "default" selection stays a byte-identical no-op.
        val stock = base()
        val official = Engine.buildPlan(stock, 2, false, null, 0, panel, battery, null)
        assertTrue(official.changes.isEmpty())
        assertArrayEquals(stock.image.entries[2].dtBytes, official.patchedDtbo.let { Engine.loadFromBytes("same.img", it).image.entries[2].dtBytes })
    }

    @Test
    fun turningOffStructuralTogglesOnFinishedImageRestoresFactoryStructure() {
        org.junit.Assume.assumeTrue("Missing fixture: ${productFile.name}", productFile.isFile)
        val img = Engine.loadFromBytes("finished.img", productFile.readBytes())
        val baseline = FastChargeEditor.detectConfig(Engine.inspectEntry(img, 2))
        assertEquals(FastChargeEditor.toggles.size, baseline.toggles.size)
        val revert = FastChargeConfig(
            values = FastChargeEditor.controls.associate { it.id to 0 },
            toggles = emptyMap(),
            restoreToggles = FastChargeEditor.toggles.map { it.id }.toSet(),
        )
        // refresh stays at the image's own 175Hz so only the structural restore is under test.
        val plan = Engine.buildPlan(img, 2, false, null, 175, panel, battery, revert)
        assertTrue("restore changes must be reported", plan.changes.any { it.property.startsWith("restore:") })
        val out = Engine.loadFromBytes("restored.img", plan.patchedDtbo)
        val blob = FdtBlob.parse(out.image.entries[2].dtBytes)
        val detected = FastChargeEditor.detectConfig(blob)
        assertTrue("all structural switches read back off", detected.toggles.isEmpty())
        assertTrue("all levels read back factory", detected.values.isEmpty())
        for (i in img.image.entries.indices) if (i != 2) {
            assertArrayEquals("entry #$i must stay byte-identical", img.image.entries[i].dtBytes, out.image.entries[i].dtBytes)
        }
    }
}
