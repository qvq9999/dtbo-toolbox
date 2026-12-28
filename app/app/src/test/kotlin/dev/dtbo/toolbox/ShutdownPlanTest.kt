package dev.dtbo.toolbox

import dev.dtbo.core.DisplayEditor
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.PowerEditor
import dev.dtbo.core.TuningProfiles
import dev.dtbo.core.fdtTreesEqual
import dev.dtbo.core.beU32
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real-image integration checks for the trimmed tuning feature set. */
class ShutdownPlanTest {
    private val realFile = File("../../analysis/device/real-dtbo-a.img")
    private val productFile = File("../../dtbo_c17第三方成品_.img")
    private val panel = "AB849 P1 A0022"
    private val battery = "silicon_p_x24"

    private fun base(): LoadedImage {
        org.junit.Assume.assumeTrue("Missing c17 fixture", realFile.isFile)
        return Engine.loadFromBytes("real-dtbo-a.img", realFile.readBytes())
    }

    @Test
    fun untouchedPlanProducesNoChanges() {
        val img = base()
        val plan = Engine.buildPlan(img, 2, false, null, 0, panel, battery)
        assertTrue("no controls touched means no tuning changes", plan.changes.isEmpty())
    }

    @Test
    fun shutdownCanBeRaisedFrom2950To3000And3060Ceiling() {
        val img = base()
        val low = Engine.buildPlan(img, 2, false, 2950, 0, panel, battery)
        assertTrue(low.changes.isNotEmpty())
        val lowImg = Engine.loadFromBytes("low.img", low.patchedDtbo)
        for (target in listOf(3000, 3060)) {
            val raised = Engine.buildPlan(lowImg, 2, false, target, 0, panel, battery)
            assertTrue("shutdown target $target must be writable", raised.changes.isNotEmpty())
            val out = FdtBlob.parse(Engine.loadFromBytes("raised-$target.img", raised.patchedDtbo).image.entries[2].dtBytes)
            val comm = out.root.walk().first { it.second.name == "oplus,comm" }.second
            assertEquals(target.toLong(), comm.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
            assertEquals((target - 100).toLong(), comm.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32())
            assertEquals(target.toLong(), comm.prop("oplus,chg_shutdown_max_mv")!!.value.beU32())
            val gauge = out.root.walk().first { it.second.name == "oplus,mms_gauge" }.second
            assertEquals(target.toLong(), gauge.child(battery)!!.prop("deep_spec,uv_thr")!!.value.beU32())
            assertEquals("gauge default stays factory", 3000L, gauge.prop("deep_spec,uv_thr")!!.value.beU32())
        }
        val rejected = runCatching { Engine.buildPlan(img, 2, false, 3061, 0, panel, battery) }
        assertTrue("3061 mV exceeds the 3060 mV ceiling", rejected.isFailure)
        val rejectedLow = runCatching { Engine.buildPlan(img, 2, false, 2799, 0, panel, battery) }
        assertTrue("2799 mV is below the 2800 mV floor", rejectedLow.isFailure)
    }

    @Test
    fun shutdownPlanKeepsNonTargetEntriesByteIdentical() {
        val img = base()
        val plan = Engine.buildPlan(img, 2, false, 2950, 0, panel, battery)
        assertTrue(plan.changes.isNotEmpty())
        val out = Engine.loadFromBytes("edited.img", plan.patchedDtbo)
        assertEquals(img.image.entries.size, out.image.entries.size)
        for (i in img.image.entries.indices) {
            if (i != 2) {
                assertArrayEquals("entry #$i must stay byte-identical", img.image.entries[i].dtBytes, out.image.entries[i].dtBytes)
            } else {
                assertFalse("target entry must change", img.image.entries[i].dtBytes.contentEquals(out.image.entries[i].dtBytes))
            }
        }
        assertTrue(plan.changes.all { it.module == "关机阈值" || it.module == "运行时配置" })
    }

    @Test
    fun shutdownBaselineIsReadFromTheLoadedImage() {
        val stock = base()
        assertEquals(3000, PowerEditor.currentShutdownMv(FdtBlob.parse(stock.image.entries[2].dtBytes)))
    }

    @Test
    fun productShutdownBaselineIsReadFromTheImage() {
        org.junit.Assume.assumeTrue("Missing c17 product", productFile.isFile)
        val product = Engine.loadFromBytes("finished.img", productFile.readBytes())
        assertEquals(2800, PowerEditor.currentShutdownMv(FdtBlob.parse(product.image.entries[2].dtBytes)))
    }

    @Test
    fun endpoint2800ShutdownSliderIsUsableAndRoundTrips() {
        // Slider must not collapse when the loaded image is already at the 2800 mV floor.
        assertEquals(3000, shutdownUiCeilingMv(2800))
        assertEquals(3000, shutdownUiCeilingMv(3000))
        assertEquals(2800, shutdownTargetForSliderLevel(0, 2800))
        assertEquals(3000, shutdownTargetForSliderLevel(3, 2800))
        assertTrue(shutdownTargetForSliderLevel(1, 2800) > 2800)
        assertTrue(shutdownTargetForSliderLevel(2, 2800) > shutdownTargetForSliderLevel(1, 2800))
        assertEquals(0, shutdownSliderLevel(2800, 2800, false))
        assertEquals(3, shutdownSliderLevel(3000, 2800, true))
        assertEquals(3, shutdownSliderLevel(3000, 3000, false))

    }

    @Test
    fun c16EndpointCanBeEdited() {
        val c16Third = File("../../GT7PRO16系统第三方修改版.img")
        org.junit.Assume.assumeTrue("Missing fixture: ${c16Third.name}", c16Third.isFile)
        val img = Engine.loadFromBytes("c16-third.img", c16Third.readBytes())
        val profile = TuningProfiles.C16_PROFILE
        val entry = 0
        val hz = DisplayEditor.currentRefreshHz(Engine.inspectEntry(img, entry), DisplayEditor.PANEL_AB849_A0022)
        assertEquals(2800, PowerEditor.currentShutdownMv(Engine.inspectEntry(img, entry)))

        val raised = Engine.buildPlan(img, entry, false, 3000, hz, DisplayEditor.PANEL_AB849_A0022, battery, null, profile)
        assertTrue("must be able to set shutdown threshold from an already-2800 image", raised.changes.any { it.module == "关机阈值" })
        val raisedImg = Engine.loadFromBytes("c16-raised.img", raised.patchedDtbo)
        val comm = FdtBlob.parse(raisedImg.image.entries[entry].dtBytes).root.walk().first { it.second.name == "oplus,comm" }.second
        assertEquals(3000L, comm.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
        assertEquals(2900L, comm.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32())
        assertEquals(3000L, comm.prop("oplus,chg_shutdown_max_mv")!!.value.beU32())

        // Lowering back to the verified 2800 floor is a real edit that restores the exact original entry bytes.
        val lowered = Engine.buildPlan(raisedImg, entry, false, 2800, hz, DisplayEditor.PANEL_AB849_A0022, battery, null, profile)
        assertTrue("lowering from 3000 to 2800 must be applicable", lowered.changes.any { it.module == "关机阈值" })
        val loweredBytes = Engine.loadFromBytes("c16-lowered.img", lowered.patchedDtbo).image.entries[entry].dtBytes
        assertTrue("lowering back restores original tree semantics", fdtTreesEqual(
            FdtBlob.parse(img.image.entries[entry].dtBytes).root,
            FdtBlob.parse(loweredBytes).root,
        ))
    }
}
