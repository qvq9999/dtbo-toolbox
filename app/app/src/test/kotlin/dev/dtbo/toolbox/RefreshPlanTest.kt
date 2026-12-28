package dev.dtbo.toolbox

import dev.dtbo.core.DisplayEditor
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.DtboEntry
import dev.dtbo.core.DtboImage
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.FdtNode
import dev.dtbo.core.FdtProperty
import dev.dtbo.core.fdtTreesEqual
import dev.dtbo.core.u32Bytes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshPlanTest {
    private val panel = DisplayEditor.PANEL_AB849_A0022

    @Test
    fun replacingAnImageProtectsDraftsAndEditsButNotPreselectedValues() {
        val baseline = FastChargeConfig(mapOf("w_pd_icl" to 1))
        val original = RefreshSelection(175)
        fun pending(hmbird: Boolean = false, shutdown: Boolean = false, refresh: RefreshSelection = original,
                    draft: String? = null, charge: FastChargeConfig = baseline) =
            hasImageEdits(hmbird, shutdown, refresh, draft, charge, baseline)
        assertTrue(!pending())
        assertTrue(pending(hmbird = true))
        assertTrue(pending(shutdown = true))
        assertTrue(pending(draft = "14"))
        assertTrue(pending(draft = ""))
        assertTrue(pending(charge = FastChargeConfig()))
        val restore = original.select(0)!!
        assertTrue(pending(refresh = restore))
        assertTrue(!pending(refresh = restore.select(175)!!))
    }

    // Same reported rates as a supported panel, but with its own timings and no backlight flag.
    private fun image(vararg rates: Int): LoadedImage {
        val entries = rates.mapIndexed { index, rate ->
            val timings = FdtNode("qcom,mdss-dsi-display-timings")
            for (hz in listOf(60, 120, rate).distinct()) {
                timings.children.add(FdtNode("timing@sa_fhd_$hz").apply {
                    props.add(FdtProperty("qcom,mdss-dsi-panel-framerate", u32Bytes(hz.toLong())))
                    props.add(FdtProperty("qcom,mdss-dsi-panel-clockrate", u32Bytes(1_100_000_000)))
                })
            }
            val root = FdtNode("")
            root.children.add(FdtNode(panel).apply { children.add(timings) })
            root.children.add(FdtNode("oplus,comm").apply {
                props.add(FdtProperty("oplus_spec,vbat_uv_thr_mv", u32Bytes(3000)))
            })
            val bytes = FdtBlob(root, ByteArray(16)).serialize()
            DtboEntry(index, bytes.size, 0, 0, 0, ByteArray(16), bytes)
        }
        val raw = DtboImage(32, 32, 4096, 0, entries.toMutableList(), ByteArray(0)).serialize()
        return Engine.loadFromBytes("synthetic.img", raw)
    }

    @Test
    fun preselectedRateDoesNotRebuildNonstandardTimings() {
        for (rate in listOf(120, 170, 175)) {
            val img = image(rate)
            val selection = RefreshSelection(img.blob(0), Engine.refreshSupport(img.blob(0), null))
            assertEquals(if (rate == 120) 0 else rate, selection.selectedHz)
            assertNull(selection.editHz)
            for (target in listOf(selection.editHz, selection.selectedHz)) {
                val plan = Engine.buildPlan(img, 0, false, null, target, null)
                assertTrue("unchanged $rate Hz: ${plan.changes}", plan.changes.isEmpty())
                assertArrayEquals(img.raw, plan.patchedDtbo)
            }
        }
    }

    @Test
    fun returningToTheImageRateClearsThePendingEdit() {
        for (baseline in listOf(0, 170, 175)) {
            val original = RefreshSelection(baseline)
            val edited = original.select(144)!!
            assertEquals(144, edited.editHz)
            assertNull(edited.select(baseline)!!.editHz)
            assertEquals(original, edited.select(baseline))
        }
    }

    @Test
    fun savedPreselectionAndExplicitDefaultRemainDistinct() {
        val original = RefreshSelection(175)
        assertNull(original.select(175)!!.editHz)
        val restore = original.select(0)!!
        assertEquals(0, restore.editHz)
        assertEquals(restore, original.select(120))
        assertEquals(restore, original.select(restore.editHz!!))
        for (bad in listOf(-1, 119, 176)) {
            assertNull(original.select(bad))
            assertThrows(IllegalArgumentException::class.java) {
                Engine.buildPlan(image(175), 0, false, null, bad, null)
            }
        }
    }

    @Test
    fun unrelatedEditPreservesEachSyncedPanelsOwnTimings() {
        val img = image(170, 120)
        val plan = Engine.buildPlan(img, 0, false, 2950, 170, panel, extraEntryIndices = listOf(1))
        assertEquals(listOf("关机阈值", "关机阈值"), plan.changes.map { it.module })
        val out = Engine.loadFromBytes("edited.img", plan.patchedDtbo)
        for (index in 0..1) {
            val before = DisplayEditor.activePanel(img.blob(index), panel)!!
            val after = DisplayEditor.activePanel(out.blob(index), panel)!!
            assertTrue("unchanged panel #$index", fdtTreesEqual(before, after))
        }
    }

    @Test
    fun explicitDefaultAndExtensionStillApplyToSyncedEntries() {
        val img = image(170, 175)
        for (hz in listOf(0, 120, 144, 166)) {
            val plan = Engine.buildPlan(img, 0, false, null, hz, null, extraEntryIndices = listOf(1))
            val out = Engine.loadFromBytes("edited.img", plan.patchedDtbo)
            for (index in 0..1) {
                assertEquals(if (hz == 120) 0 else hz, DisplayEditor.currentRefreshHz(out.blob(index), panel))
            }
        }
    }
}
