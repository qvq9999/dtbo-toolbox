package dev.dtbo.toolbox

import dev.dtbo.core.Confidence
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.FastChargeEditor
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.ImageAssessment
import dev.dtbo.core.Lineage
import dev.dtbo.core.PowerEditor
import dev.dtbo.core.TuningProfiles
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Engine.buildPlan integration with lineage profiles, multi-entry sync and revert guarantees. */
class C16PlanProfileTest {
    private val c16StockFile = File("../../gt7pro16.10.500版本dtbo.img")
    private val c16ProdFile = File("../../GT7PRO16系统第三方修改版.img")
    private val panel = "qcom,mdss_dsi_panel_AB849_P_1_A0022_dsc_cmd"
    private val battery = "silicon_p_x24"

    private fun load(f: File): LoadedImage {
        org.junit.Assume.assumeTrue("Missing fixture: ${f.name}", f.isFile)
        return Engine.loadFromBytes(f.name, f.readBytes())
    }

    @Test
    fun loadDetectsC16LineageAndDefaultImportPlanChangesNothingByteForByte() {
        for ((file, expectedEntry) in listOf(c16StockFile to 5, c16ProdFile to 0)) {
            val img = load(file)
            val a = img.assessment!!
            assertEquals(Lineage.SUN_C16_16_10_500, a.lineage)
            assertEquals(Confidence.HIGH, a.confidence)

            val profile = TuningProfiles.forLineage(a.lineage)!!
            val ds = profile.dataset
            val blob = Engine.inspectEntry(img, expectedEntry)
            val det = if (FastChargeEditor.isLayoutSupported(blob, ds)) FastChargeEditor.detectConfig(blob, ds) else FastChargeConfig()
            // Mirror AppState.refreshEntry: refreshTargetHz is preselected from currentRefreshHz (0 on stock, 175 on third-party).
            val hz = dev.dtbo.core.DisplayEditor.currentRefreshHz(blob, panel)
            val plan = Engine.buildPlan(
                img, expectedEntry, false, null, hz, panel, battery, det,
                profile = profile,
            )
            assertTrue("no-op import must have empty changes for ${file.name}: ${plan.changes}", plan.changes.isEmpty())
            val out = DtboImageParse(plan.patchedDtbo)
            assertEquals(img.image.entries.size, out.size)
            for (i in out.indices) {
                assertArrayEquals("entry #$i DTB bytes unchanged (${file.name})", img.image.entries[i].dtBytes, out[i])
            }
            // Selecting explicit default 120Hz on a 175Hz image restores 120Hz timings without adding c17's backlight prop.
            val toDefault = Engine.buildPlan(img, expectedEntry, false, null, 0, panel, battery, det, profile = profile)
            val afterDefault = FdtBlob.parse(DtboImageEntries(plan = toDefault, idx = expectedEntry))
            val p = dev.dtbo.core.DisplayEditor.activePanel(afterDefault, panel)!!
            assertEquals(listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@oa_fhd_120"), p.child("qcom,mdss-dsi-display-timings")!!.childNames())
            assertEquals(null, p.prop("oplus,panel_backlight_check_disable"))
        }
    }

    private fun DtboImageParse(raw: ByteArray) =
        dev.dtbo.core.DtboImage.parse(raw).entries.map { it.dtBytes }
    private fun DtboImageEntries(plan: PatchPlan, idx: Int) =
        dev.dtbo.core.DtboImage.parse(plan.patchedDtbo).entries[idx].dtBytes

    @Test
    fun unknownLineageLocksFastChargeUnlessProfileExplicitlyGiven() {
        val base = load(c16StockFile)
        val unknownImg = base.copy(
            assessment = ImageAssessment(Lineage.UNKNOWN, Confidence.MEDIUM, true, false, "测试未知", emptyList(), emptyList()),
        )
        val rejected = runCatching {
            Engine.buildPlan(unknownImg, 5, false, null, 0, panel, battery, FastChargeConfig(mapOf("w_pd_icl" to 1)))
        }
        assertTrue("unknown lineage without explicit profile rejects fast-charge writes", rejected.isFailure)

        // With explicit C16 profile after manual confirmation, writes succeed.
        val plan = Engine.buildPlan(
            unknownImg, 5, false, null, 0, panel, battery, FastChargeConfig(mapOf("w_pd_icl" to 1)),
            profile = TuningProfiles.C16_PROFILE,
        )
        assertTrue(plan.changes.any { it.property == "level:w_pd_icl" })
    }

    @Test
    fun siblingSyncWritesOnlyRequestedEntriesAndLeavesOthersByteIdentical() {
        val img = load(c16StockFile)
        val ds = TuningProfiles.C16_PROFILE.dataset
        val plan = Engine.buildPlan(
            img, 5, false, null, 0, panel, battery, FastChargeConfig(mapOf("w_pd_icl" to 1)),
            profile = TuningProfiles.C16_PROFILE, extraEntryIndices = listOf(4),
        )
        val out = dev.dtbo.core.DtboImage.parse(plan.patchedDtbo).entries
        for (i in out.indices) {
            if (i == 4 || i == 5) {
                assertFalse("sibling target #$i modified", out[i].dtBytes.contentEquals(img.image.entries[i].dtBytes))
            } else {
                assertArrayEquals("non-target entry #$i untouched", img.image.entries[i].dtBytes, out[i].dtBytes)
            }
            // Fast charge level 1 reads back on patched entries under C16 profile
            val b = FdtBlob.parse(out[i].dtBytes)
            val expectedLv = if (i == 4 || i == 5) 1 else 0
            assertEquals("level at #$i", expectedLv.toLong(), FastChargeEditor.currentLevel(b, FastChargeEditor.control("w_pd_icl", ds)!!, ds).toLong())
        }
    }

    @Test
    fun factoryRestoreOnC16ThirdPartyRestoresFactoryDetection() {
        val img = load(c16ProdFile)
        val profile = TuningProfiles.C16_PROFILE
        val ds = profile.dataset
        val factory = FastChargeConfig(
            values = ds.controls.associate { it.id to 0 },
            toggles = emptyMap(),
            restoreToggles = ds.toggles.map { it.id }.toSet(),
        )
        // Keep display at the image's own 175 so only fast charge is under test.
        val plan = Engine.buildPlan(img, 0, false, null, 175, panel, battery, factory, profile = profile)
        assertTrue(plan.changes.isNotEmpty())
        val outBytes = dev.dtbo.core.DtboImage.parse(plan.patchedDtbo).entries[0].dtBytes
        val outBlob = FdtBlob.parse(outBytes)
        val det = FastChargeEditor.detectConfig(outBlob, ds)
        assertTrue("all fast-charge values back to factory after factory restore: ${det.values}", det.values.isEmpty())
        assertTrue("all structural switches back to factory: ${det.toggles}", det.toggles.isEmpty())
        for (i in 1 until img.image.entries.size) {
            assertArrayEquals(img.image.entries[i].dtBytes, dev.dtbo.core.DtboImage.parse(plan.patchedDtbo).entries[i].dtBytes)
        }
    }
}
