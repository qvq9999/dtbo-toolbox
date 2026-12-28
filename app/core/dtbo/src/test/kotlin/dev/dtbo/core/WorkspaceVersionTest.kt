package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        val real = load(realFile)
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
    }

    @Test
    fun olderMultiProjectImageUsesOfflineFallback() {
        assumeTrue("Missing optional dtbo700.img", oldFile.isFile)
        val old = requireNotNull(load(oldFile))
        run {
            // project-id is a multi-cell list in this generation; both cells must be read.
            val eu = DtboCompatibility.profile(old, 1)!!
            assertEquals(listOf(0x6505L, 0x6506L), eu.projectIds)
            assertEquals(listOf(0x280L, 0x10000L, 0x281L, 0x10000L, 0x27cL, 0x10000L), eu.msmIds)
            assertTrue(eu.supportedProfiles.isEmpty(), "only AB849 P1 A0022 is supported for display overclock")
            assertTrue(eu.panels.any { it.contains("AA613") })

            val pick = DtboCompatibility.pick(old, "24600", "2", runtimePanel, isRuntimePartition = false)
            assertEquals(2, pick.index, "fallback to bootloader index 2")
            assertFalse(pick.projectMatched, "Prado projects 0x64d3/0x6505/0x6507 are not this phone's 0x6018")
            assertFalse(pick.panelMatched)
            assertTrue(pick.supportedProfiles.isEmpty())
            assertTrue(pick.reason.contains("未识别到已适配面板"), pick.reason)
        }
    }

    @Test
    fun c17RefreshOptionsMatchProductTimingNodes() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        assumeTrue("product reference absent: $finishedFile", finishedFile.exists())
        val real = load(realFile) ?: return
        val product = load(finishedFile) ?: return
        val idx = 2
        val original = FdtBlob.parse(real.entries[idx].dtBytes)
        val support = DisplayEditor.scan(original, runtimePanel, autoDiscover = true)
        assertTrue(support.found && support.has120 && support.whitelisted)
        assertFalse(support.usedFallback)
        assertEquals(listOf(runtimePanel), support.targets)

        val expectedNames = mapOf(
            144 to listOf("timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
            165 to listOf("timing@sa_fhd_165", "timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
            175 to listOf("timing@sa_fhd_175", "timing@sa_fhd_165", "timing@sa_fhd_144", "timing@sa_fhd_90", "timing@sa_fhd_120"),
        )
        val productPanel = DisplayEditor.activePanel(FdtBlob.parse(product.entries[idx].dtBytes), runtimePanel)!!
        val productTimings = productPanel.child(timings)!!
        for ((hz, names) in expectedNames) {
            val blob = FdtBlob.parse(real.entries[idx].dtBytes)
            val changes = ArrayList<Change>()
            assertEquals(names.size, DisplayEditor.overclock(blob, runtimePanel, hz, changes, autoDiscover = true))
            val panel = DisplayEditor.activePanel(blob, runtimePanel)!!
            val dt = panel.child(timings)!!
            assertEquals(names, dt.childNames())
            for (name in names) {
                val ref = productTimings.child(name)!!
                val got = dt.child(name)!!
                assertEquals(ref.props.map { it.name }.toSet(), got.props.map { it.name }.toSet(), "$hz/$name prop set")
                for (p in ref.props) assertContentEquals(p.value, got.prop(p.name)!!.value, "$hz/$name/${p.name}")
            }
            assertTrue(changes.isNotEmpty() && changes.all { it.module == "屏幕超频" })
            val again = ArrayList<Change>()
            assertEquals(names.size, DisplayEditor.overclock(blob, runtimePanel, hz, again, autoDiscover = true))
            assertTrue(again.isEmpty())
            val beforePanels = DisplayInspector.panels(FdtBlob.parse(real.entries[idx].dtBytes))
            for (other in beforePanels.filter { it.name != runtimePanel }) {
                assertEquals(other, DisplayInspector.panels(blob).first { it.name == other.name }, "unrelated panel ${other.name} must stay unchanged")
            }
        }
        // 120Hz stays official stock: no timing or property changes.
        val official = FdtBlob.parse(real.entries[idx].dtBytes)
        val beforeSerial = official.serialize()
        val officialChanges = ArrayList<Change>()
        assertEquals(0, DisplayEditor.overclock(official, runtimePanel, 120, officialChanges, autoDiscover = true))
        assertTrue(officialChanges.isEmpty())
        assertContentEquals(beforeSerial, official.serialize())
    }

    @Test
    fun onlyProductPanelIsWhitelistedAndLegacyAa613IsReadOnly() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        val real = load(realFile) ?: return
        val blob = FdtBlob.parse(real.entries[2].dtBytes)
        assertEquals(listOf(runtimePanel), DisplayEditor.supportedPanels(blob))
        val aa613 = "panel_AA613_P_3_A0034_dsc_vid"
        assertFalse(DisplayEditor.isWhitelisted(aa613))
        assertFalse(DisplayEditor.scan(blob, aa613).whitelisted)
        val changes = ArrayList<Change>()
        assertEquals(0, DisplayEditor.overclock(blob, aa613, 144, changes))
        assertTrue(changes.isEmpty())
        // Old-generation fixture, when present in the workspace, must also stay read-only.
        val old = load(oldFile)
        if (old != null) {
            val oldBlob = FdtBlob.parse(old.entries[2].dtBytes)
            val oldAa = DisplayInspector.panels(oldBlob).map { it.name }.first { it.contains("AA613") }
            assertFalse(DisplayEditor.isWhitelisted(oldAa))
            assertEquals(0, DisplayEditor.overclock(oldBlob, oldAa, 144, changes, autoDiscover = true))
            assertEquals(0, DisplayEditor.overclock(oldBlob, runtimePanel, 175, changes, autoDiscover = true))
            assertTrue(changes.isEmpty())
        }
    }

    @Test
    fun hmbirdAndShutdownRecognizeBothGenerations() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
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
            val rebuilt = DtboImage(img.headerSize, img.entrySize, img.pageSize, img.headerVersion, rebuiltEntries, ByteArray(0)).serialize()
            val check = DtboImage.parse(rebuilt)
            assertEquals(img.entries.size, check.entries.size)
            assertFalse(check.entries[idx].dtBytes.contentEquals(img.entries[idx].dtBytes))
            for (i in img.entries.indices) if (i != idx) assertTrue(check.entries[i].dtBytes.contentEquals(img.entries[i].dtBytes), "$label entry #$i must stay byte-identical")
        }
    }

    @Test
    fun finishedThirdPartyImageIsRecognisedWithoutStacking175() {
        assumeTrue("finished third-party fixture absent: $finishedFile", finishedFile.exists())
        val finished = load(finishedFile) ?: return
        val blob = FdtBlob.parse(finished.entries[2].dtBytes)
        // Finished image already carries the full 175Hz timing set: requesting 175 again is a no-op.
        val support = DisplayEditor.scan(blob, runtimePanel, autoDiscover = true)
        assertTrue(support.found && support.has120 && support.whitelisted)
        val timingCountBefore = DisplayEditor.activePanel(blob, runtimePanel)!!.child(timings)!!.children.size
        val ocChanges = ArrayList<Change>()
        assertEquals(5, DisplayEditor.overclock(blob, runtimePanel, 175, ocChanges, autoDiscover = true))
        assertTrue(ocChanges.isEmpty())
        assertEquals(timingCountBefore, DisplayEditor.activePanel(blob, runtimePanel)!!.child(timings)!!.children.size)
    }
}
