package dev.dtbo.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
    fun dtboTableRoundTripPreservesEntriesAndAlignment() {
        val blob = fixture()
        val a = blob.serialize()
        val second = FdtBlob(root = FdtNode("").also { it.children.add(FdtNode("other")) }, reserve = ByteArray(16)).serialize()
        val img = DtboImage(32, 32, 4096, 0, mutableListOf(
            DtboEntry(0, a.size, 0, 0x605f, 0, ByteArray(16).also { it[0] = 1 }, a),
            DtboEntry(1, second.size, 0, 0x6018, 3, ByteArray(16), second),
        ), ByteArray(0), 0, "")
        val raw = img.serialize()
        val parsed = DtboImage.parse(raw, sha256Hex(raw))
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
    fun runtimeBatteryProfileIsOverlaidBeforeShutdownTuning() {
        val active = fixture()
        val (commPath, comm) = active.root.walk().first { it.second.name == "oplus,comm" }
        comm.children.add(node("silicon_p_x23").apply {
            props.add(FdtProperty("oplus_spec,vbat_uv_thr_mv", u32Bytes(3000)))
            props.add(FdtProperty("oplus_spec,vbat_charging_uv_thr_mv", u32Bytes(2900)))
            props.add(FdtProperty("oplus,chg_shutdown_max_mv", u32Bytes(3000)))
        })
        val template = fixture()
        val templateComm = template.root.walk().first { it.second.name == "oplus,comm" }.second
        templateComm.children.add(node("silicon_p_x24").apply {
            props.add(FdtProperty("oplus_spec,vbat_uv_thr_mv", u32Bytes(3000)))
            props.add(FdtProperty("oplus_spec,vbat_charging_uv_thr_mv", u32Bytes(2900)))
            props.add(FdtProperty("oplus,chg_shutdown_max_mv", u32Bytes(3000)))
            props.add(FdtProperty("oplus,impedance_unit", u32Bytes(0x1234)))
        })
        var fix = node("__local_fixups__")
        template.root.children.add(fix)
        for (part in commPath.split('/').filter { it.isNotEmpty() }) {
            val next = fix.child(part) ?: FdtNode(part).also { fix.children.add(it) }
            fix = next
        }
        fix.children.add(node("silicon_p_x24").apply { props.add(FdtProperty("oplus,impedance_unit", u32Bytes(0))) })

        val changes = ArrayList<Change>()
        val result = PowerEditor.ensureRuntimeProfile(active, "silicon_p_x24", listOf(template), setOf("oplus,comm"), changes)
        assertEquals(listOf(commPath), result.inserted)
        assertTrue(result.unresolved.isEmpty())
        val x24 = comm.child("silicon_p_x24")!!
        assertEquals(3, x24.props.size, "phandle properties requiring local fixups must not be cloned")
        assertNull(x24.prop("oplus,impedance_unit"))
        assertNotNull(templateComm.child("silicon_p_x24"), "template entry must remain untouched")

        PowerEditor.setShutdownVoltage(active, 2950, changes, "silicon_p_x24")
        assertEquals(2950L, x24.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
        assertEquals(2850L, x24.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32())
        assertEquals(2950L, x24.prop("oplus,chg_shutdown_max_mv")!!.value.beU32())
        assertEquals(2850L, comm.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32(), "default charger node follows the target")
        val x23 = comm.child("silicon_p_x23")!!
        assertEquals(3000L, x23.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32(), "unused battery profiles stay factory")
        assertEquals(2900L, x23.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32())
        assertEquals(3000L, x23.prop("oplus,chg_shutdown_max_mv")!!.value.beU32())
        assertEquals(3000L, templateComm.child("silicon_p_x24")!!.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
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
    fun experimentalOverclockAddsIndependent144TimingAndKeepsNative120() {
        val blob = fixture()
        assertTrue(DisplayEditor.isWhitelisted(DisplayEditor.PANEL_AB849_A0022))
        val support = DisplayEditor.scan(blob, DisplayEditor.PANEL_AB849_A0022)
        assertTrue(support.found && support.has120 && support.whitelisted)
        val changes = ArrayList<Change>()
        assertEquals(1, DisplayEditor.overclock(blob, DisplayEditor.PANEL_AB849_A0022, 144, changes))
        val panel = DisplayEditor.activePanel(blob, DisplayEditor.PANEL_AB849_A0022)!!
        val dt = panel.child("qcom,mdss-dsi-display-timings")!!
        val t60 = dt.child("timing@sa_fhd_60")!!
        val t120 = dt.child("timing@sa_fhd_120")!!
        val t144 = dt.child("timing@sa_fhd_144")!!
        // Native timings stay byte-for-byte as before; 144 Hz is an additional profile.
        assertEquals(60L, t60.prop("qcom,mdss-dsi-panel-framerate")!!.value.beU32())
        assertEquals(120L, t120.prop("qcom,mdss-dsi-panel-framerate")!!.value.beU32())
        assertEquals(0x42603000L, t120.prop("qcom,mdss-dsi-panel-clockrate")!!.value.beU32())
        assertEquals(listOf(120L, 10L, 1L), t120.prop("oplus,adfr-min-fps-mapping-table")!!.value.u32s())
        assertEquals(1L, t120.prop("cell-index")!!.value.beU32())
        assertEquals(listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@sa_fhd_144"), dt.childNames())
        // Clone differs only in the profile fields; property order and every other byte are copied.
        assertEquals(t120.props.map { it.name }, t144.props.map { it.name })
        val overridden = setOf(
            "qcom,mdss-dsi-panel-framerate", "qcom,mdss-dsi-panel-clockrate",
            "oplus,adfr-min-fps-mapping-table", "cell-index",
        )
        for (p in t120.props) if (p.name !in overridden) {
            assertContentEquals(p.value, t144.prop(p.name)!!.value, "${p.name} must be cloned unchanged")
        }
        assertEquals(144L, t144.prop("qcom,mdss-dsi-panel-framerate")!!.value.beU32())
        assertEquals(1_349_683_200L, t144.prop("qcom,mdss-dsi-panel-clockrate")!!.value.beU32())
        assertEquals(listOf(144L, 10L, 1L), t144.prop("oplus,adfr-min-fps-mapping-table")!!.value.u32s())
        assertEquals(2L, t144.prop("cell-index")!!.value.beU32())
        assertEquals(4, changes.size)
        assertTrue(changes.all { it.module == "屏幕超频" && it.path.endsWith("/timing@sa_fhd_144") && it.oldValue == "(无)" })
        assertTrue(changes.any { it.property == "qcom,mdss-dsi-panel-framerate" && it.newValue == "144 Hz" })
        assertTrue(changes.any { it.property == "qcom,mdss-dsi-panel-clockrate" && it.newValue == "0x50728800" })
        assertTrue(changes.any { it.property == "cell-index" && it.newValue == "2" })

        // Re-running must not stack another 144 Hz timing.
        val again = ArrayList<Change>()
        assertEquals(1, DisplayEditor.overclock(blob, DisplayEditor.PANEL_AB849_A0022, 144, again))
        assertTrue(again.isEmpty())
        assertEquals(1, dt.children.count { it.prop("qcom,mdss-dsi-panel-framerate")?.value?.beU32() == 144L })
        // Non-whitelisted panels are refused.
        assertEquals(0, DisplayEditor.overclock(blob, "some_other_panel", 144, ArrayList()))
    }
}
