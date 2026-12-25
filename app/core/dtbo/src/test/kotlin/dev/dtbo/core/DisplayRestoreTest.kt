package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Choosing the official 120Hz default must really remove extension timings from a tuned baseline. */
class DisplayRestoreTest {
    private val stockFile = File("../../../analysis/device/real-dtbo-a.img")
    private val productFile = File("../../../dtbo_c17第三方成品_.img")
    private val panel = DisplayEditor.PANEL_AB849_A0022
    private val timings = "qcom,mdss-dsi-display-timings"

    private fun read(file: File): FdtBlob? = if (file.exists()) FdtBlob.parse(DtboImage.parse(file.readBytes()).entries[2].dtBytes) else null

    private fun timingNodesEqual(a: FdtNode, b: FdtNode) {
        assertEquals(b.name, a.name, "timing node name")
        assertEquals(b.props.map { it.name }, a.props.map { it.name }, "property order in ${b.name}")
        for (i in b.props.indices) assertContentEquals(b.props[i].value, a.props[i].value, "property ${b.props[i].name} in ${b.name}")
    }

    private fun timingNodesSemanticallyEqual(a: FdtNode, b: FdtNode) {
        assertEquals(b.name, a.name, "timing node name")
        val pa = a.props.associate { it.name to it.value }
        val pb = b.props.associate { it.name to it.value }
        assertEquals(pb.keys, pa.keys, "property names in ${b.name}")
        for ((name, value) in pb) assertContentEquals(value, pa[name], "property $name in ${b.name}")
    }

    @Test
    fun defaultOnProductImageRestoresStockTimingsAndBacklightProperties() {
        assumeTrue("fixtures absent", stockFile.exists() && productFile.exists())
        val stock = read(stockFile) ?: return
        val blob = read(productFile) ?: return
        assertEquals(175, DisplayEditor.currentRefreshHz(blob, panel))
        val changes = ArrayList<Change>()
        assertEquals(3, DisplayEditor.restoreStock(blob, panel, changes, autoDiscover = true))
        assertTrue(changes.any { it.property == "default_timing_set" && it.module == "屏幕超频" })
        assertTrue(changes.any { it.property == "oplus,panel_backlight_check_disable" })
        assertEquals(0, DisplayEditor.currentRefreshHz(blob, panel), "default must read back as official 120Hz")

        val stockPanel = DisplayEditor.activePanel(stock, panel)!!
        val restoredPanel = DisplayEditor.activePanel(blob, panel)!!
        val expected = stockPanel.child(timings)!!.children
        val actual = restoredPanel.child(timings)!!.children
        assertEquals(listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@oa_fhd_120"), actual.map { it.name })
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) timingNodesEqual(actual[i], expected[i])

        val propName = ReplicaDisplayStockData.BACKLIGHT_CHECK_DISABLE
        val anchor = ReplicaDisplayStockData.BACKLIGHT_CHECK_ANCHOR
        val restored = restoredPanel.prop(propName)
        assertNotNull(restored, "stock backlight-check property restored on main panel")
        assertEquals(0, restored.value.size)
        val names = restoredPanel.props.map { it.name }
        assertEquals(names.indexOf(anchor) - 1, names.indexOf(propName), "restored at original position")
        for (suffix in listOf("_t0evt", "_bigdc", "_smalldc")) {
            val p = blob.root.walk().map { it.second }.first { it.name == panel + suffix && it.child(timings) != null }
            assertNotNull(p.prop(propName), "backlight-check restored on $suffix")
            assertEquals(0, p.prop(propName)!!.value.size)
        }

        // Applying default again is a no-op.
        val again = ArrayList<Change>()
        assertEquals(3, DisplayEditor.restoreStock(blob, panel, again, autoDiscover = true))
        assertTrue(again.isEmpty(), "restore must be idempotent")
    }

    @Test
    fun stockImageAlreadyAtDefaultIsByteIdenticalNoOp() {
        assumeTrue("stock fixture absent", stockFile.exists())
        val blob = read(stockFile) ?: return
        val before = blob.serialize()
        val changes = ArrayList<Change>()
        assertEquals(3, DisplayEditor.restoreStock(blob, panel, changes, autoDiscover = true))
        assertTrue(changes.isEmpty())
        assertContentEquals(before, blob.serialize())
    }

    @Test
    fun defaultAnd175RoundTripOnProductBaseline() {
        assumeTrue("fixtures absent", stockFile.exists() && productFile.exists())
        val original = read(productFile) ?: return
        val blob = read(productFile) ?: return
        val originalPanel = DisplayEditor.activePanel(original, panel)!!
        val originalTimings = originalPanel.child(timings)!!.children.map { it.deepCopy() }

        val changes = ArrayList<Change>()
        DisplayEditor.restoreStock(blob, panel, changes, autoDiscover = true)
        val back = ArrayList<Change>()
        assertEquals(5, DisplayEditor.overclock(blob, panel, 175, back, autoDiscover = true))
        assertTrue(back.any { it.property == "product_timing_set" })
        assertTrue(back.any { it.property == "oplus,panel_backlight_check_disable" })
        assertEquals(175, DisplayEditor.currentRefreshHz(blob, panel))
        val restored = DisplayEditor.activePanel(blob, panel)!!
        val actualTimings = restored.child(timings)!!.children
        assertEquals(originalTimings.size, actualTimings.size)
        // The product FDT happens to store properties in reverse order; the app rebuilds the same
        // properties from stock order, so compare by name/value here (byte order was already
        // verified against the stock baseline above and by the parity oracle).
        for (i in originalTimings.indices) timingNodesSemanticallyEqual(actualTimings[i], originalTimings[i])
        assertTrue(restored.prop(ReplicaDisplayStockData.BACKLIGHT_CHECK_DISABLE) == null)
    }

    @Test
    fun custom170BuildsInterpolatedTimingAndReverts() {
        assumeTrue("stock fixture absent", stockFile.exists())
        val blob = read(stockFile) ?: return
        val changes = ArrayList<Change>()
        assertEquals(5, DisplayEditor.overclock(blob, panel, 170, changes, autoDiscover = true))
        assertEquals(170, DisplayEditor.currentRefreshHz(blob, panel))
        val p = DisplayEditor.activePanel(blob, panel)!!
        val nodes = p.child(timings)!!.children
        assertEquals(
            listOf("timing@sa_fhd_170", "timing@sa_fhd_165", "timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
            nodes.map { it.name },
        )
        val custom = nodes.first { it.name == "timing@sa_fhd_170" }
        assertEquals(170L, custom.prop("qcom,mdss-dsi-panel-framerate")!!.value.beU32())
        assertEquals(1_565_600_000L, custom.prop("qcom,mdss-dsi-panel-clockrate")!!.value.beU32())
        assertEquals(listOf(170L, 10L, 1L), custom.prop("oplus,adfr-min-fps-mapping-table")!!.value.u32s())
        val cells = nodes.mapNotNull { it.prop("cell-index")?.value?.takeIf { v -> v.size == 4 }?.beU32() }
        assertEquals(cells.size, cells.toSet().size, "cell-index must stay unique")

        val again = ArrayList<Change>()
        assertEquals(5, DisplayEditor.overclock(blob, panel, 170, again, autoDiscover = true))
        assertTrue(again.isEmpty(), "custom apply must be idempotent")

        val back = ArrayList<Change>()
        assertEquals(3, DisplayEditor.restoreStock(blob, panel, back, autoDiscover = true))
        assertEquals(0, DisplayEditor.currentRefreshHz(blob, panel))
        assertEquals(
            listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@oa_fhd_120"),
            DisplayEditor.activePanel(blob, panel)!!.child(timings)!!.children.map { it.name },
        )
    }

    @Test
    fun overclockRejectsOutOfRange() {
        assumeTrue("stock fixture absent", stockFile.exists())
        val blob = read(stockFile) ?: return
        assertTrue(runCatching { DisplayEditor.overclock(blob, panel, 176, ArrayList(), autoDiscover = true) }.isFailure)
        assertTrue(runCatching { DisplayEditor.overclock(blob, panel, 119, ArrayList(), autoDiscover = true) }.isFailure)
    }
}
