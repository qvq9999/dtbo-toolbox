package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Real-binary regression tests for the two DTBO generations present in the workspace:
 *  - analysis/device/real-dtbo-a.img: Sun / c17-300, 6 entries, AB849 P1 A0022 panel.
 *  - dtbo700.img: older volcano/Prado layout, 10 entries, AA613 P3/P7 A0034 panels.
 * They are skipped only when the workspace fixtures are absent.
 */
class WorkspaceVersionTest {
    private val realFile = File("../../../analysis/device/real-dtbo-a.img")
    private val oldFile = File("../../../dtbo700.img")
    private val finishedFile = File("../../../dtbo_c17第三方成品_.img")
    private val runtimePanel = DisplayEditor.PANEL_AB849_A0022
    private val timings = "qcom,mdss-dsi-display-timings"

    private fun load(file: File): DtboImage? = if (file.exists()) DtboImage.parse(file.readBytes()) else null

    private fun timingNode(blob: FdtBlob, panel: String, timing: String? = null): FdtNode {
        val children = DisplayEditor.activePanel(blob, panel)!!.child(timings)!!.children
        return if (timing != null) children.first { it.name == timing }
        else children.first { it.prop("qcom,mdss-dsi-panel-framerate")?.value?.beU32() == 120L }
    }

    private fun u32(blob: FdtBlob, panel: String, prop: String): Long =
        timingNode(blob, panel).prop(prop)!!.value.beU32()

    private fun u32At(blob: FdtBlob, panel: String, timing: String, prop: String): Long =
        timingNode(blob, panel, timing).prop(prop)!!.value.beU32()

    @Test
    fun targetRecognitionReadsEachImagesOwnIdentityAndPanels() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        assumeTrue("old dtbo700 fixture absent: $oldFile", oldFile.exists())
        val real = load(realFile)
        val old = load(oldFile)
        if (real != null) {
            val pick = DtboCompatibility.pick(real, "24600", "2", runtimePanel, isRuntimePartition = false)
            assertEquals(2, pick.index)
            assertTrue(pick.projectMatched)
            assertTrue(pick.panelMatched)
            assertEquals(listOf("AB849 P1 A0022"), pick.supportedProfiles)
            assertTrue(pick.reason.contains("project-id 0x6018 命中"))
            // Imported c17-300 file still resolves the same runtime-compatible overlay.
            val imported = DtboCompatibility.pick(real, "24600", "2", runtimePanel, isRuntimePartition = false)
            assertEquals(2, imported.index)
        }
        if (old != null) {
            // project-id is a multi-cell list in this generation; both cells must be read.
            val eu = DtboCompatibility.profile(old, 1)!!
            assertEquals(listOf(0x6505L, 0x6506L), eu.projectIds)
            assertEquals(listOf(0x280L, 0x10000L, 0x281L, 0x10000L, 0x27cL, 0x10000L), eu.msmIds)
            assertTrue(eu.supportedProfiles.containsAll(listOf("AA613 P3 A0034", "AA613 P7 A0034")))

            val pick = DtboCompatibility.pick(old, "24600", "2", runtimePanel, isRuntimePartition = false)
            assertEquals(2, pick.index, "bootloader index 2 carries the supported AA613 profiles")
            assertFalse(pick.projectMatched, "Prado projects 0x64d3/0x6505/0x6507 are not this phone's 0x6018")
            assertFalse(pick.panelMatched)
            assertEquals(setOf("AA613 P3 A0034", "AA613 P7 A0034"), pick.supportedProfiles.toSet())
            assertTrue(pick.reason.contains("离线镜像"), pick.reason)
            assertTrue(pick.reason.contains("仅修改该文件"), pick.reason)
        }
    }

    @Test
    fun c17GenerationAddsIndependent144TimingAndKeepsNativeTimings() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        val real = load(realFile) ?: return
        val idx = 2
        val original = FdtBlob.parse(real.entries[idx].dtBytes)
        val support = DisplayEditor.scan(original, runtimePanel, autoDiscover = true)
        assertTrue(support.found && support.has120 && support.whitelisted)
        assertFalse(support.usedFallback)
        assertEquals(listOf(runtimePanel), support.targets)

        val oldClock = u32At(original, runtimePanel, "timing@sa_fhd_120", "qcom,mdss-dsi-panel-clockrate")
        val oldMap = timingNode(original, runtimePanel, "timing@sa_fhd_120").prop("oplus,adfr-min-fps-mapping-table")?.value?.u32s()
        val template = timingNode(original, runtimePanel, "timing@sa_fhd_120").deepCopy()
        val changes = ArrayList<Change>()
        // The finished third-party image adds timing@sa_fhd_144 instead of overwriting native 120 Hz.
        assertEquals(1, DisplayEditor.overclock(original, runtimePanel, 144, changes, autoDiscover = true))
        val edited = FdtBlob.parse(original.serialize())
        // Native 60/120 timings (including the OA 120 variant) remain at their original values.
        for (name in listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@oa_fhd_120")) {
            val before = timingNode(FdtBlob.parse(real.entries[idx].dtBytes), runtimePanel, name)
            val after = timingNode(edited, runtimePanel, name)
            assertEquals(before.props.map { it.name }, after.props.map { it.name }, "$name property order")
            for (p in before.props) assertContentEquals(p.value, after.prop(p.name)!!.value, "$name/${p.name} must stay native")
        }
        val clone = timingNode(edited, runtimePanel, "timing@sa_fhd_144")
        val expectedClock = 1_349_683_200L
        assertEquals(Math.round(oldClock * 1.212), expectedClock)
        assertEquals(144L, u32At(edited, runtimePanel, "timing@sa_fhd_144", "qcom,mdss-dsi-panel-framerate"))
        assertEquals(expectedClock, u32At(edited, runtimePanel, "timing@sa_fhd_144", "qcom,mdss-dsi-panel-clockrate"))
        assertEquals(3L, u32At(edited, runtimePanel, "timing@sa_fhd_144", "cell-index"), "cells 0,1,2 are native; next free is 3")
        val newMap = clone.prop("oplus,adfr-min-fps-mapping-table")?.value?.u32s()
        if (oldMap != null) {
            assertEquals(144L, newMap!![0])
            assertEquals(oldMap.drop(1), newMap.drop(1))
        }
        // Whole-node clone: same property order, same 104 properties, commands/PHY bytes identical.
        assertEquals(template.props.map { it.name }, clone.props.map { it.name })
        val overridden = setOf("qcom,mdss-dsi-panel-framerate", "qcom,mdss-dsi-panel-clockrate", "oplus,adfr-min-fps-mapping-table", "cell-index")
        for (p in template.props) if (p.name !in overridden) {
            assertContentEquals(p.value, clone.prop(p.name)!!.value, "${p.name} must be copied from timing@sa_fhd_120")
        }
        assertEquals(4, changes.size)
        assertTrue(changes.any { it.property.endsWith("framerate") && it.oldValue == "(无)" && it.newValue == "144 Hz" })
        assertTrue(changes.any { it.property.endsWith("clockrate") && it.newValue == "0x%x".format(expectedClock) })
        assertTrue(changes.any { it.property == "cell-index" && it.newValue == "3" })
        assertTrue(changes.all { it.module == "屏幕超频" })
        // Existing 144 Hz profile (the finished image already has one) is detected, not duplicated.
        val second = ArrayList<Change>()
        assertEquals(1, DisplayEditor.overclock(edited, runtimePanel, 144, second, autoDiscover = true))
        assertTrue(second.isEmpty())
        val count144 = DisplayEditor.activePanel(edited, runtimePanel)!!.child(timings)!!
            .children.count { it.prop("qcom,mdss-dsi-panel-framerate")?.value?.beU32() == 144L }
        assertEquals(1, count144)

        val beforePanels = DisplayInspector.panels(FdtBlob.parse(real.entries[idx].dtBytes))
        val afterPanels = DisplayInspector.panels(edited)
        for (other in beforePanels.filter { it.name != runtimePanel }) {
            assertEquals(other, afterPanels.first { it.name == other.name }, "unrelated panel ${other.name} must stay unchanged")
        }
    }

    @Test
    fun olderGenerationAutoResolvesAa613AndEditsOnlyItsOwnFields() {
        assumeTrue("old dtbo700 fixture absent: $oldFile", oldFile.exists())
        val old = load(oldFile) ?: return
        val idx = 2
        val p3 = DisplayEditor.PANEL_AA613_P3_A0034
        val p7 = DisplayEditor.PANEL_AA613_P7_A0034
        val original = FdtBlob.parse(old.entries[idx].dtBytes)
        // Runtime phone reports AB849, which is absent from this older image. Recognition falls back
        // to the verified profiles actually present in this entry, never the phone's panel name.
        val support = DisplayEditor.scan(original, runtimePanel, autoDiscover = true)
        assertTrue(support.found && support.has120 && support.whitelisted)
        assertTrue(support.usedFallback)
        assertEquals(setOf(p3, p7), support.targets.toSet())
        assertEquals(setOf("AA613 P3 A0034", "AA613 P7 A0034"), support.profiles.toSet())
        val strict = DisplayEditor.scan(original, runtimePanel)
        assertFalse(strict.found, "strict exact-name callers keep their original behavior")

        val oldClockP3 = u32(original, p3, "qcom,mdss-dsi-panel-clockrate")
        val oldClockP7 = u32(original, p7, "qcom,mdss-dsi-panel-clockrate")
        assertEquals(120L, u32At(original, p3, "timing@0", "qcom,mdss-dsi-panel-framerate"))
        assertEquals(120L, u32At(original, p7, "timing@0", "qcom,mdss-dsi-panel-framerate"))
        val changes = ArrayList<Change>()
        assertEquals(2, DisplayEditor.overclock(original, runtimePanel, 144, changes, autoDiscover = true))
        val edited = FdtBlob.parse(original.serialize())
        assertEquals(144L, u32At(edited, p3, "timing@0", "qcom,mdss-dsi-panel-framerate"))
        assertEquals(144L, u32At(edited, p7, "timing@0", "qcom,mdss-dsi-panel-framerate"))
        assertEquals(Math.round(oldClockP3 * 1.2), u32At(edited, p3, "timing@0", "qcom,mdss-dsi-panel-clockrate"))
        assertEquals(Math.round(oldClockP7 * 1.2), u32At(edited, p7, "timing@0", "qcom,mdss-dsi-panel-clockrate"))
        assertNotEquals(oldClockP3, oldClockP7, "P3 and P7 use different native pixel clocks")
        assertTrue(changes.any { it.path.contains("AA613_P_3_A0034") && it.property.endsWith("framerate") })
        assertTrue(changes.any { it.path.contains("AA613_P_7_A0034") && it.property.endsWith("clockrate") })
        assertEquals(2, changes.count { it.property.endsWith("framerate") })
        assertEquals(2, changes.count { it.property.endsWith("clockrate") })

        val beforePanels = DisplayInspector.panels(FdtBlob.parse(old.entries[idx].dtBytes))
        val afterPanels = DisplayInspector.panels(edited)
        for (other in beforePanels.filter { it.name != p3 && it.name != p7 }) {
            assertEquals(other, afterPanels.first { it.name == other.name }, "unrelated panel ${other.name} must stay unchanged")
        }
    }

    @Test
    fun hmbirdAndShutdownRecognizeBothGenerations() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        assumeTrue("old dtbo700 fixture absent: $oldFile", oldFile.exists())
        val cases = listOfNotNull(load(realFile)?.let { "real" to it }, load(oldFile)?.let { "old" to it })
        if (cases.isEmpty()) return
        for ((label, img) in cases) {
            val idx = 2
            val blob = FdtBlob.parse(img.entries[idx].dtBytes)
            val changes = ArrayList<Change>()
            val h = HmbirdPatcher.apply(blob, changes)
            val thresholds = PowerEditor.thresholds(blob)
            val lowered = PowerEditor.setShutdownVoltage(blob, 2800, changes)
            println("VERSION_MODULE_PROBE $label hmbird=${h.applied}/${h.targetFragments}/${h.anchorRoles} thresholds=${thresholds.size} lowered=$lowered changes=${changes.size}")
            assertTrue(h.targetFragments.isNotEmpty(), "$label HMBird should find the &soc PMIC/reboot anchor fragments")
            assertTrue(thresholds.isNotEmpty(), "$label should expose shutdown thresholds")
            assertTrue(lowered > 0, "$label should lower shutdown thresholds")
            assertTrue(changes.all { it.module == "风驰" || it.module == "关机阈值" || it.module == "运行时配置" }, "only HMBird and shutdown may change")
            // Round-trip and rebuild: only entry #2 differs; every other overlay stays byte-identical.
            val rebuiltEntries = img.entries.map { it.copy(custom = it.custom.copyOf(), dtBytes = it.dtBytes.copyOf()) }.toMutableList()
            rebuiltEntries[idx].dtBytes = blob.serialize()
            val rebuilt = DtboImage(img.headerSize, img.entrySize, img.pageSize, img.headerVersion, rebuiltEntries, ByteArray(0), 0, "").serialize()
            val check = DtboImage.parse(rebuilt)
            assertEquals(img.entries.size, check.entries.size)
            assertFalse(check.entries[idx].dtBytes.contentEquals(img.entries[idx].dtBytes))
            for (i in img.entries.indices) if (i != idx) assertTrue(check.entries[i].dtBytes.contentEquals(img.entries[i].dtBytes), "$label entry #$i must stay byte-identical")
        }
    }

    @Test
    fun runtimeX24ProfileIsSynthesizedForActiveEntryAndPersists() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        val img = load(realFile)!!
        val active = FdtBlob.parse(img.entries[2].dtBytes)
        val templates = img.entries.indices.filter { it != 2 }.map { FdtBlob.parse(img.entries[it].dtBytes) }
        val changes = ArrayList<Change>()
        val parents = setOf("oplus,wired", "oplus,comm", "oplus,ufcs_charge", "oplus,pps_charge", "oplus,mms_gauge")
        val result = PowerEditor.ensureRuntimeProfile(active, "silicon_p_x24", templates, parents, changes)
        assertEquals(
            setOf("oplus,wired", "oplus,comm", "oplus,ufcs_charge", "oplus,pps_charge"),
            result.inserted.map { it.substringAfterLast('/') }.toSet(),
        )
        assertTrue(result.unresolved.isEmpty())
        val comm24 = active.root.walk().first { it.second.name == "oplus,comm" }.second.child("silicon_p_x24")
        assertNotNull(comm24)
        val ufcs24 = active.root.walk().first { it.second.name == "oplus,ufcs_charge" }.second.child("silicon_p_x24")
        assertNotNull(ufcs24)
        assertTrue(ufcs24.prop("oplus,impedance_unit") == null, "phandle requiring relocation must stay inherited from base")

        PowerEditor.setShutdownVoltage(active, 2950, changes, "silicon_p_x24")
        val reparsed = FdtBlob.parse(active.serialize())
        val persisted = reparsed.root.walk().first { it.second.name == "oplus,comm" }.second.child("silicon_p_x24")!!
        assertEquals(2950L, persisted.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
        assertEquals(2850L, persisted.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32())
        assertEquals(2950L, persisted.prop("oplus,chg_shutdown_max_mv")!!.value.beU32())
        val comm = reparsed.root.walk().first { it.second.name == "oplus,comm" }.second
        val commX23 = comm.child("silicon_p_x23")
        if (commX23 != null) {
            assertEquals(3000L, commX23.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32(), "unused comm x23 profile stays factory")
            assertEquals(2900L, commX23.prop("oplus_spec,vbat_charging_uv_thr_mv")!!.value.beU32())
            assertEquals(3000L, commX23.prop("oplus,chg_shutdown_max_mv")!!.value.beU32())
        }
        val gauge = reparsed.root.walk().first { it.second.name == "oplus,mms_gauge" }.second
        assertEquals(3000L, gauge.prop("deep_spec,uv_thr")!!.value.beU32(), "gauge default deep_spec stays factory")
        assertEquals(2950L, gauge.child("silicon_p_x24")!!.prop("deep_spec,uv_thr")!!.value.beU32())
        assertEquals(3000L, gauge.child("silicon_p_x23")!!.prop("deep_spec,uv_thr")!!.value.beU32(), "unused gauge x23 stays factory")
        assertEquals(3000L, templates[1].root.walk().first { it.second.name == "oplus,comm" }.second.child("silicon_p_x24")!!.prop("oplus_spec,vbat_uv_thr_mv")!!.value.beU32())
    }

    @Test
    fun finishedThirdPartyImageIsRecognisedWithoutStacking144() {
        assumeTrue("finished third-party fixture absent: $finishedFile", finishedFile.exists())
        val finished = load(finishedFile) ?: return
        val blob = FdtBlob.parse(finished.entries[2].dtBytes)
        // Finished image already carries timing@sa_fhd_144: requesting 144 again is a no-op.
        val support = DisplayEditor.scan(blob, runtimePanel, autoDiscover = true)
        assertTrue(support.found && support.has120 && support.whitelisted)
        val timingCountBefore = DisplayEditor.activePanel(blob, runtimePanel)!!.child(timings)!!.children.size
        val ocChanges = ArrayList<Change>()
        assertEquals(1, DisplayEditor.overclock(blob, runtimePanel, 144, ocChanges, autoDiscover = true))
        assertTrue(ocChanges.isEmpty())
        assertEquals(timingCountBefore, DisplayEditor.activePanel(blob, runtimePanel)!!.child(timings)!!.children.size)
    }
}
