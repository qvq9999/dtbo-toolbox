package dev.dtbo.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CoreTest {
    private fun node(name: String, vararg kids: FdtNode): FdtNode = FdtNode(name).apply { children.addAll(kids) }

    private fun fixture(): FdtBlob {
        val root = FdtNode("")
        val f15 = node("fragment@15")
        f15.props.add(FdtProperty("target", u32Bytes(0xffffffffL)))
        val ov15 = node("__overlay__")
        ov15.children.add(node("reboot_reason"))
        ov15.children.add(node("pmic-pon-log"))
        ov15.children.add(node("regulator-ocp-notifier"))
        f15.children.add(ov15)
        root.children.add(f15)

        val f18 = node("fragment@18")
        f18.props.add(FdtProperty("target", u32Bytes(0xffffffffL)))
        val ov18 = node("__overlay__")
        val wired = node("oplus,wired")
        wired.props.add(FdtProperty("oplus_spec,vbat_uv_thr_mv", u32Bytes(3000)))
        wired.props.add(FdtProperty("oplus,chg_shutdown_max_mv", u32Bytes(3000)))
        ov18.children.add(wired)
        val common = node("oplus,comm")
        common.props.add(FdtProperty("oplus_spec,vbat_charging_uv_thr_mv", u32Bytes(2900)))
        ov18.children.add(common)
        f18.children.add(ov18)
        root.children.add(f18)

        val f42 = node("fragment@42")
        f42.props.add(FdtProperty("target", u32Bytes(0xffffffffL)))
        f42.children.add(node("__overlay__", node("oplus-pmic-monitor-log")))
        root.children.add(f42)

        val panels = node("qcom,mdss_mdp@ae00000")
        val panel = node(DisplayEditor.PANEL_AB849_A0022)
        panel.props.add(FdtProperty("qcom,mdss-dsi-panel-framerate", u32Bytes(120)))
        val dt = node("qcom,mdss-dsi-display-timings")
        dt.children.add(node("timing@sa_fhd_60").apply {
            props.add(FdtProperty("qcom,mdss-dsi-panel-framerate", u32Bytes(60)))
            props.add(FdtProperty("qcom,mdss-dsi-panel-clockrate", "B`0".encodeToByteArray() + 0))
            props.add(FdtProperty("cell-index", u32Bytes(0)))
        })
        dt.children.add(node("timing@sa_fhd_120").apply {
            props.add(FdtProperty("qcom,mdss-dsi-panel-framerate", u32Bytes(120)))
            props.add(FdtProperty("qcom,mdss-mdp-transfer-time-us", u32Bytes(0x3d24)))
            props.add(FdtProperty("qcom,mdss-dsi-panel-clockrate", u32Bytes(0x42603000)))
            props.add(FdtProperty("oplus,adfr-min-fps-mapping-table", u32Bytes(120) + u32Bytes(10) + u32Bytes(1)))
            props.add(FdtProperty("cell-index", u32Bytes(1)))
        })
        panel.children.add(dt)
        panels.children.add(panel)
        root.children.add(panels)

        val fix = node("__fixups__")
        fix.props.add(FdtProperty("soc", "/fragment@15:target:0".encodeToByteArray() + 0 + "/fragment@18:target:0".encodeToByteArray() + 0))
        root.children.add(fix)
        return FdtBlob(root, ByteArray(16))
    }

    @Test
    fun fdtRoundTripIsByteStable() {
        val blob = fixture()
        val a = blob.serialize()
        val parsed = FdtBlob.parse(a)
        val b = parsed.serialize()
        assertContentEquals(a, b, "parse->serialize must be byte identical")
        assertEquals(FdtBlob.FDT_MAGIC, a.beU32(0).toInt())
        assertEquals(a.size, a.beU32(4).toInt())
        assertEquals(3000L, parsed.root.walk().first { it.second.name == "oplus,wired" }.second.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
    }

    @Test
    fun lightweightFdtRetainsTraversalOrderAndIndependentPropertyValues() {
        val raw = fixture().serialize()
        val padded = raw + byteArrayOf(1, 2)
        val full = FdtBlob.parse(padded)
        val light = FdtBlob.parse(padded, keepOriginal = false)
        padded.fill(0)
        assertContentEquals(raw, full.original)
        assertNull(light.original)
        assertContentEquals(raw, light.serialize())
        assertEquals(light.root.walk().map { it.second }.toList(), light.root.nodes().toList())

        val targets = light.root.nodes().mapNotNull { it.prop("target") }.toList()
        assertSame(targets[0].name, targets[1].name)
        targets[0].value.fill(0)
        assertEquals(0xffffffffL, targets[1].value.beU32())
    }

    @Test
    fun dtboTableRoundTripPreservesEntriesAndAlignment() {
        val blob = fixture()
        val a = blob.serialize()
        val second = FdtBlob(root = FdtNode("").also { it.children.add(FdtNode("other")) }, reserve = ByteArray(16)).serialize()
        val img = DtboImage(32, 32, 4096, 0, mutableListOf(
            DtboEntry(0, a.size, 0, 0x605f, 0, ByteArray(16).also { it[0] = 1 }, a),
            DtboEntry(1, second.size, 0, 0x6018, 3, ByteArray(16), second),
        ), ByteArray(0))
        val raw = img.serialize()
        val parsed = DtboImage.parse(raw)
        assertEquals(2, parsed.entries.size)
        assertEquals(4096, parsed.entries[0].dtOffset)
        assertEquals(0, parsed.entries[0].dtOffset % 4096)
        assertEquals(0, parsed.entries[1].dtOffset % 4096)
        assertEquals(0x605fL, parsed.entries[0].id)
        assertEquals(3L, parsed.entries[1].rev)
        assertContentEquals(a, parsed.entries[0].dtBytes)
        assertContentEquals(second, parsed.entries[1].dtBytes)
        assertContentEquals(raw, parsed.serialize())
        assertTrue(parsed.entries[0].dtBytes.size == parsed.entries[0].dtSize)
    }

    @Test
    fun cachedEntrySelectionMatchesFreshParsingWithOrWithoutTrailingData() {
        val entries = listOf(FdtBlob(node(""), ByteArray(16)), fixture()).mapIndexed { index, blob ->
            val data = blob.serialize()
            DtboEntry(index, data.size, 0, 0, 0, ByteArray(16), data)
        }
        val raw = DtboImage(32, 32, 4096, 0, entries.toMutableList(), ByteArray(0)).serialize()
        val tail = byteArrayOf(5, 6, 7)
        val full = DtboImage.parse(raw + tail)
        val light = DtboImage.parse(raw + tail, keepTrailing = false)
        assertContentEquals(tail, full.trailing)
        assertTrue(light.trailing.isEmpty())
        assertContentEquals(raw, light.serialize())
        val blobs = light.entries.map { FdtBlob.parse(it.dtBytes, keepOriginal = false) }
        val panel = DisplayEditor.PANEL_AB849_A0022
        for (runtime in listOf(false, true)) {
            val expected = DtboCompatibility.pick(full, null, "0", panel, runtime)
            assertEquals(if (runtime) 0 else 1, expected.index)
            assertEquals(expected, DtboCompatibility.pick(light, null, "0", panel, runtime, blobs = blobs))
            assertEquals(expected, DtboCompatibility.pick(light, null, "0", panel, runtime, blobs = blobs.take(1)))
        }
    }

    @Test
    fun fastChargeDetectionRebuildsLabelsWhenFixupsChange() {
        val blob = fixture()
        val wired = blob.root.nodes().first { it.name == "oplus,wired" }
        wired.props.add(FdtProperty("oplus_spec,pd-iclmax-ma", u32Bytes(3000)))
        wired.props.add(FdtProperty("oplus_spec,qc-iclmax-ma", u32Bytes(3000)))
        val control = assertNotNull(FastChargeEditor.control("w_pd_icl"))
        assertEquals(FastChargeEditor.MAX_LEVEL, FastChargeEditor.currentLevel(blob, control))
        blob.root.child("__fixups__")!!.props.clear()
        assertEquals(0, FastChargeEditor.currentLevel(blob, control))
    }

    @Test
    fun hmbirdInsertsOnlyUnderSocFixupAnchor() {
        val blob = fixture()
        val s = HmbirdPatcher.scan(blob)
        assertEquals(listOf("fragment@15"), s.targetFragments)
        assertTrue(s.anchorRoles.contains("reboot_reason"))
        assertFalse(s.alreadyPresent)
        val changes = ArrayList<Change>()
        val applied = HmbirdPatcher.apply(blob, changes)
        assertTrue(applied.applied)
        assertEquals(1, applied.targetFragments.size)
        // fragment@42 has a new-style anchor but its target is NOT fixed up to soc -> untouched
        val f42 = blob.root.child("fragment@42")!!
        assertEquals(listOf("oplus-pmic-monitor-log"), f42.child("__overlay__")!!.childNames())
        val ov = blob.root.child("fragment@15")!!.child("__overlay__")!!
        val h = ov.child("oplus,hmbird")
        assertNotNull(h, "oplus,hmbird missing in fragment@15")
        assertEquals("oplus,hmbird", ov.children[0].name)
        assertEquals("HMBIRD_OGKI", h.child("version_type")!!.stringProp("type"))
        assertEquals("reboot_reason", ov.children[1].name, "existing children must follow the inserted node")
        assertEquals(1, changes.size)
        val again = HmbirdPatcher.apply(blob, changes)
        assertFalse(again.applied)
        assertTrue(again.alreadyPresent)
        val reparsed = FdtBlob.parse(blob.serialize())
        assertEquals(
            "HMBIRD_OGKI",
            reparsed.root.child("fragment@15")!!.child("__overlay__")!!.child("oplus,hmbird")!!.child("version_type")!!.stringProp("type"),
        )
    }

    @Test
    fun hmbirdRefusesToGuessWhenSocFixupIsMissing() {
        val blob = fixture()
        val fixups = blob.root.child("__fixups__")!!
        fixups.props.removeAll { it.name == "soc" }
        val scan = HmbirdPatcher.scan(blob)
        assertTrue(scan.targetFragments.isEmpty())
        val changes = ArrayList<Change>()
        val applied = HmbirdPatcher.apply(blob, changes)
        assertFalse(applied.applied)
        assertTrue(changes.isEmpty())
        assertTrue(blob.root.walk().none { it.second.name == "oplus,hmbird" })
    }

    @Test
    fun powerEditorsSetShutdownBothWays() {
        val blob = fixture()
        val th = PowerEditor.thresholds(blob)
        assertEquals(3, th.size)
        val changes = ArrayList<Change>()
        val n = PowerEditor.setShutdownVoltage(blob, 2800, changes)
        assertEquals(3, n)
        val after = PowerEditor.thresholds(blob).associate { it.name to it.value }
        assertEquals(2800L, after["oplus_spec,vbat_uv_thr_mv"])
        assertEquals(2800L, after["oplus,chg_shutdown_max_mv"])
        assertEquals(2700L, after["oplus_spec,vbat_charging_uv_thr_mv"])
        assertTrue(changes.all { it.module == "关机阈值" })
        changes.clear()
        assertEquals(3, PowerEditor.setShutdownVoltage(blob, 3060, changes), "raising up to the 3060 mV ceiling must be writable")
        val raised = PowerEditor.thresholds(blob).associate { it.name to it.value }
        assertEquals(3060L, raised["oplus_spec,vbat_uv_thr_mv"])
        assertEquals(3060L, raised["oplus,chg_shutdown_max_mv"])
        assertEquals(2960L, raised["oplus_spec,vbat_charging_uv_thr_mv"])
        for (outOfRange in listOf(2799, 3061)) {
            val rejected = runCatching { PowerEditor.setShutdownVoltage(blob, outOfRange, changes) }.exceptionOrNull()
            assertTrue(rejected is IllegalArgumentException, "$outOfRange mV must be rejected")
            assertEquals(3060L, PowerEditor.thresholds(blob).first { it.name == "oplus_spec,vbat_uv_thr_mv" }.value)
        }
    }

    @Test
    fun shutdownAlsoLowersDeepDischargeProtection() {
        val blob = fixture()
        val wired = blob.root.walk().first { it.second.name == "oplus,wired" }.second
        wired.props.add(FdtProperty("deep_spec,uv_thr", u32Bytes(3000)))
        val changes = ArrayList<Change>()
        PowerEditor.setShutdownVoltage(blob, 2950, changes)
        assertEquals(2950L, wired.prop("deep_spec,uv_thr")!!.value.beU32())
    }

    @Test
    fun scopedShutdownOnlyMovesRuntimeDeepDischargeThreshold() {
        val blob = fixture()
        val gauge = node("oplus,mms_gauge").apply {
            props.add(FdtProperty("deep_spec,uv_thr", u32Bytes(3000)))
        }
        gauge.children.add(node("silicon_p_x23").apply {
            props.add(FdtProperty("deep_spec,uv_thr", u32Bytes(3000)))
        })
        gauge.children.add(node("silicon_p_x24").apply {
            props.add(FdtProperty("deep_spec,uv_thr", u32Bytes(3000)))
        })
        val wired = blob.root.walk().first { it.second.name == "oplus,wired" }.second
        val overlay = blob.root.walk().first { it.second.children.any { child -> child === wired } }.second
        overlay.children.add(gauge)
        val changes = ArrayList<Change>()
        assertTrue(PowerEditor.setShutdownVoltage(blob, 2800, changes, "silicon_p_x24") > 0)
        assertEquals(3000L, gauge.prop("deep_spec,uv_thr")!!.value.beU32(), "gauge default stays factory")
        assertEquals(3000L, gauge.child("silicon_p_x23")!!.prop("deep_spec,uv_thr")!!.value.beU32(), "unused x23 stays factory")
        assertEquals(2800L, gauge.child("silicon_p_x24")!!.prop("deep_spec,uv_thr")!!.value.beU32(), "runtime x24 follows the target")
        assertTrue(changes.any { it.path.endsWith("/silicon_p_x24") && it.property == "deep_spec,uv_thr" })
        assertTrue(changes.none { it.path.endsWith("/silicon_p_x23") && it.property == "deep_spec,uv_thr" })
    }

    @Test
    fun displayInspectorReadsPanelsWithoutEditing() {
        val blob = fixture()
        val panels = DisplayInspector.panels(blob)
        assertEquals(1, panels.size)
        val p = panels[0]
        assertEquals(DisplayEditor.PANEL_AB849_A0022, p.name)
        assertEquals(listOf(60L, 120L), p.timings.map { it.fps })
        assertEquals(1L, p.timings[1].cellIndex)
        assertFalse(p.dynClk)
    }

    @Test
    fun thirdPartyRefreshOptionsCover144165175And120StaysOfficialDefault() {
        assertTrue(DisplayEditor.isWhitelisted(DisplayEditor.PANEL_AB849_A0022))
        val expectedNames = mapOf(
            144 to listOf("timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
            165 to listOf("timing@sa_fhd_165", "timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
            175 to listOf("timing@sa_fhd_175", "timing@sa_fhd_165", "timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
        )
        val expectedClocks = mapOf(90 to 1_349_683_200L, 120 to 1_123_622_400L, 144 to 1_349_683_200L, 165 to 1_531_200_000L, 175 to 1_600_000_000L)
        for ((hz, names) in expectedNames) {
            val blob = fixture()
            val panel = DisplayEditor.activePanel(blob, DisplayEditor.PANEL_AB849_A0022)!!
            panel.props.add(FdtProperty("oplus,panel_backlight_check_disable", ByteArray(0)))
            val changes = ArrayList<Change>()
            assertEquals(names.size, DisplayEditor.overclock(blob, DisplayEditor.PANEL_AB849_A0022, hz, changes), "hz=$hz")
            val dt = panel.child("qcom,mdss-dsi-display-timings")!!
            assertEquals(names, dt.childNames())
            assertTrue(panel.prop("oplus,panel_backlight_check_disable") == null)
            for (name in names) {
                val t = dt.child(name)!!
                val fps = t.prop("qcom,mdss-dsi-panel-framerate")!!.value.beU32()
                assertEquals(expectedClocks[fps.toInt()], t.prop("qcom,mdss-dsi-panel-clockrate")!!.value.beU32())
                assertEquals(fps, t.prop("oplus,adfr-min-fps-mapping-table")!!.value.u32s().first())
            }
            assertTrue(changes.isNotEmpty() && changes.all { it.module == "屏幕超频" })
            // Idempotent on already applied image.
            val again = ArrayList<Change>()
            assertEquals(names.size, DisplayEditor.overclock(blob, DisplayEditor.PANEL_AB849_A0022, hz, again))
            assertTrue(again.isEmpty())
        }
        // 0 and 120 keep official factory timings; non-whitelisted panels refused.
        val off = fixture()
        val before = off.serialize()
        val official = ArrayList<Change>()
        assertEquals(0, DisplayEditor.overclock(off, DisplayEditor.PANEL_AB849_A0022, 120, official))
        assertTrue(official.isEmpty())
        assertContentEquals(before, off.serialize())
        assertEquals(0, DisplayEditor.overclock(off, DisplayEditor.PANEL_AB849_A0022, 0, ArrayList()))
        assertEquals(0, DisplayEditor.overclock(off, "other_panel", 144, ArrayList()))
    }

    @Test
    fun productOverclockFailsClosedWhenSourceClockMissing() {
        val blob = fixture()
        val panel = DisplayEditor.activePanel(blob, DisplayEditor.PANEL_AB849_A0022)!!
        val dt = panel.child("qcom,mdss-dsi-display-timings")!!
        val t120 = dt.child("timing@sa_fhd_120")!!
        t120.props.removeAll { it.name == "qcom,mdss-dsi-panel-clockrate" }
        val before = blob.serialize()
        val changes = ArrayList<Change>()
        assertEquals(0, DisplayEditor.overclock(blob, DisplayEditor.PANEL_AB849_A0022, 144, changes))
        assertTrue(changes.isEmpty())
        assertContentEquals(before, blob.serialize())
    }
}
