package dev.dtbo.core

import java.io.File
import java.util.TreeMap
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lineage auto-detection and the c16 (16.10.500) tuning profile dataset. */
class C16ProfileTest {
    private val c16StockFile = File("../../../gt7pro16.10.500版本dtbo.img")
    private val c16ProdFile = File("../../../GT7PRO16系统第三方修改版.img")
    private val c17StockFile = File("../../../analysis/device/real-dtbo-a.img")
    private val c17ProdFile = File("../../../dtbo_c17第三方成品_.img")
    private val panel = DisplayEditor.PANEL_AB849_A0022
    private val timings = "qcom,mdss-dsi-display-timings"

    private fun load(f: File): DtboImage? = if (f.exists()) DtboImage.parse(f.readBytes()) else null

    private fun prop(node: FdtNode, name: String): ByteArray? = node.prop(name)?.value

    private fun findNode(root: FdtNode, pred: (FdtNode) -> Boolean): FdtNode? = root.walk().map { it.second }.firstOrNull(pred)

    private fun allPropsBytes(root: FdtNode): Map<String, ByteArray> {
        val out = TreeMap<String, ByteArray>()
        fun rec(n: FdtNode, path: String) {
            val cur = if (n.name.isEmpty()) path else "$path/${n.name}"
            for (p in n.props) out["$cur::${p.name}"] = p.value.copyOf()
            val cnt = HashMap<String, Int>()
            for (c in n.children) {
                val i = cnt[c.name] ?: 0; cnt[c.name] = i + 1
                rec(c, "$cur/" + if (i == 0) c.name else "${c.name}#$i")
            }
        }
        rec(root, "")
        return out
    }

    // ---- A. Lineage recognition ----

    @Test
    fun lineageDetectedOnC16AndC17ForOfficialAndThirdPartyImages() {
        val c16s = load(c16StockFile); val c16p = load(c16ProdFile)
        assumeTrue("c16 fixtures missing", c16s != null && c16p != null)
        val c17s = load(c17StockFile); val c17p = load(c17ProdFile)
        assumeTrue("c17 fixtures missing", c17s != null && c17p != null)

        for ((img, expected, jz) in listOf(
            Triple(c16s!!, Lineage.SUN_C16_16_10_500, false),
            Triple(c16p!!, Lineage.SUN_C16_16_10_500, true),
            Triple(c17s!!, Lineage.SUN_C17_300, false), // hmbird present does not change lineage
            Triple(c17p!!, Lineage.SUN_C17_300, true),
        )) {
            val a = ImageLineageDetector.assess(img)
            assertEquals(expected, a.lineage, img.entries.size.toString())
            assertEquals(Confidence.HIGH, a.confidence, a.warnings.joinToString())
            assertEquals(jz, a.hasJzmodTag)
            assertTrue(a.isSunFamily)
        }

        // Version must NOT depend on model jzmod tag: strip jzmod_dtb from every entry's model and re-test.
        val strippedEntries = c16p.entries.map { e ->
            val b = FdtBlob.parse(e.dtBytes)
            val m = b.root.prop("model")!!
            m.value = (m.value.decodeToString().trimEnd('\u0000').substringBefore("jzmod_dtb").trimEnd() + "\u0000").encodeToByteArray()
            e.copy(dtBytes = b.serialize())
        }.toMutableList()
        val strippedImg = DtboImage(c16p.headerSize, c16p.entrySize, c16p.pageSize, c16p.headerVersion, strippedEntries, ByteArray(0))
        val sa = ImageLineageDetector.assess(strippedImg)
        assertEquals(Lineage.SUN_C16_16_10_500, sa.lineage, "lineage independent of model tag")
        assertFalse(sa.hasJzmodTag)
    }

    @Test
    fun mixedVersionWitnessesFallBackToUnknownAndNoDefaultProfile() {
        val c16s = load(c16StockFile) ?: return
        val entries = c16s.entries.map { e ->
            val b = FdtBlob.parse(e.dtBytes)
            // Inject a strong c17 witness (oplus,chg_recovery/chg_state_keep) into every overlay to force mixed evidence
            val ov = b.root.children.first { it.child("__overlay__") != null && it.child("__overlay__")!!.child("oplus,wired") != null }.child("__overlay__")!!
            val rec = FdtNode("oplus,chg_recovery")
            rec.children.add(FdtNode("chg_state_keep"))
            ov.children.add(rec)
            e.copy(dtBytes = b.serialize())
        }.toMutableList()
        val img = DtboImage(c16s.headerSize, c16s.entrySize, c16s.pageSize, c16s.headerVersion, entries, ByteArray(0))
        val a = ImageLineageDetector.assess(img)
        assertEquals(Lineage.UNKNOWN, a.lineage)
        assertTrue(a.isSunFamily)
        assertNull(TuningProfiles.forLineage(a.lineage), "UNKNOWN lineage has no auto fast-charge profile")
        assertNotNull(TuningProfiles.forLineage(Lineage.SUN_C16_16_10_500))
        assertNotNull(TuningProfiles.forLineage(Lineage.SUN_C17_300))
    }

    @Test
    fun entryPickUsesPreferredHardwareVariantWhenDtboIdxDoesNotMatch() {
        val c16s = load(c16StockFile) ?: return
        val pick = DtboCompatibility.pick(c16s, "24600", "2", panel, false, listOf(40L))
        assertEquals(5, pick.index, "hw40 variant (#5) preferred over first-listed #4")
        assertTrue(pick.projectMatched && pick.panelMatched)
        assertTrue(pick.reason.contains("project-id 0x6018 命中"))
        assertTrue(pick.reason.contains("dtbo_idx"))
    }

    // ---- B/C. C16 dataset semantics ----

    @Test
    fun c16StockHasZeroFalsePositiveAndC16ThirdPartyReadsFullEndpoint() {
        val c16s = load(c16StockFile) ?: return
        val c16p = load(c16ProdFile) ?: return
        val ds = TuningProfiles.C16_PROFILE.dataset
        assertNull(FastChargeEditor.control("u_core_arr", ds), "u_core_arr is not a delta on c16 lineage")
        assertNotNull(FastChargeEditor.control("w_vb_offset", ds))
        for (tid in listOf("sw_ezreclaim", "sw_mem_trim", "sw_sensor_trace")) {
            assertFalse(ds.toggles.any { it.id == tid }, "$tid must not exist on c16 profile")
        }
        for (si in listOf(4, 5)) {
            val blob = FdtBlob.parse(c16s.entries[si].dtBytes)
            assertTrue(FastChargeEditor.isLayoutSupported(blob, ds))
            val cfg = FastChargeEditor.detectConfig(blob, ds)
            assertTrue(cfg.values.isEmpty(), "c16 stock entry #$si has no non-zero levels: ${cfg.values}")
            assertTrue(cfg.toggles.isEmpty(), "c16 stock entry #$si has no applied toggles")
            assertEquals(0, DisplayEditor.currentRefreshHz(blob, panel))
        }
        for (pi in c16p.entries.indices) {
            val blob = FdtBlob.parse(c16p.entries[pi].dtBytes)
            val cfg = FastChargeEditor.detectConfig(blob, ds)
            val projIds = FdtBlob.parse(c16p.entries[pi].dtBytes).root.prop("oplus,project-id")!!.value.u32s()
            if (0x6018L in projIds) {
                // Dataset baseline variant (0x6018): exact full endpoint readback + idempotent apply.
                assertEquals(ds.controls.size, cfg.values.size, "all c16 profile controls read back non-zero on 3rd-party #$pi")
                assertTrue(cfg.values.values.all { it == FastChargeEditor.MAX_LEVEL }, "levels: ${cfg.values}")
            } else {
                assertTrue(cfg.values.isNotEmpty(), "tuned variant #$pi still recognised as tuned")
            }
            assertEquals(ds.toggles.size, cfg.toggles.size, "all 4 c16 toggles read back on")
            assertEquals(175, DisplayEditor.currentRefreshHz(blob, panel))
            assertTrue(HmbirdPatcher.scan(blob).alreadyPresent)
            assertEquals(2800, PowerEditor.currentShutdownMv(blob))
            if (0x6018L in projIds) {
                // Applying the detected config is a pure no-op on the baseline variant.
                val before = blob.serialize()
                val ch = ArrayList<Change>()
                assertEquals(0, FastChargeEditor.apply(blob, cfg, ch, ds))
                assertTrue(ch.isEmpty())
                assertContentEquals(before, blob.serialize())
            }
        }
    }

    private fun segParts(seg: String): Pair<String, Int> {
        val i = seg.lastIndexOf('#')
        if (i >= 0) seg.substring(i + 1).toIntOrNull()?.let { return seg.substring(0, i) to it }
        return seg to 0
    }
    private fun childSegments(node: FdtNode): List<Pair<FdtNode, String>> {
        val seen = HashMap<String, Int>()
        return node.children.map { c ->
            val k = seen[c.name] ?: 0; seen[c.name] = k + 1
            c to (if (k == 0) c.name else "${c.name}#$k")
        }
    }
    private fun flatten(ov: FdtNode): Pair<Map<String, FdtNode>, Map<String, ByteArray>> {
        val nodes = HashMap<String, FdtNode>(); val props = HashMap<String, ByteArray>()
        fun visit(n: FdtNode, rel: String) {
            nodes[rel] = n
            for (p in n.props) props["$rel|${p.name}"] = p.value
            for ((c, seg) in childSegments(n)) visit(c, if (rel.isEmpty()) seg else "$rel/$seg")
        }
        visit(ov, "")
        return nodes to props
    }
    private fun localPhMap(ov: FdtNode): Map<Long, String> {
        val out = HashMap<Long, String>()
        for ((rel, n) in flatten(ov).first) {
            val ph = n.prop("phandle")
            if (ph != null && ph.value.size == 4) out[ph.value.beU32()] = rel
        }
        return out
    }
    private fun localFixOffsets(root: FdtNode, fragName: String): Map<String, Set<Int>> {
        val lf = root.child("__local_fixups__") ?: return emptyMap()
        val lfFrag = lf.children.firstOrNull { it.name == fragName } ?: return emptyMap()
        val overlay = lfFrag.child("__overlay__") ?: return emptyMap()
        val out = HashMap<String, MutableSet<Int>>()
        fun visit(n: FdtNode, rel: String) {
            for (p in n.props) for (off in p.value.u32s()) out.getOrPut("$rel|${p.name}") { HashSet() }.add(off.toInt())
            for ((c, seg) in childSegments(n)) visit(c, if (rel.isEmpty()) seg else "$rel/$seg")
        }
        visit(overlay, "")
        return out
    }
    private fun targetLabels(root: FdtNode, frag: FdtNode): Set<String> {
        val fx = root.child("__fixups__") ?: return emptySet()
        val prefix = "/${frag.name}:target:"
        return fx.props.filter { p -> p.value.decodeToString().trimEnd('\u0000').split('\u0000').any { it.startsWith(prefix) } }.map { it.name }.toSet()
    }
    private fun findNodeByPath(root: FdtNode, pathStr: String): FdtNode? {
        var cur: FdtNode? = root
        for (part in pathStr.split('/')) { if (part.isEmpty()) continue; cur = cur?.child(part) }
        return cur
    }

    @Test
    fun c16ProfileMaxedReproducesThirdPartySemanticsAndFactoryRestoreRecoversStock() {
        val c16s = load(c16StockFile) ?: return
        val c16p = load(c16ProdFile) ?: return
        val ds = TuningProfiles.C16_PROFILE.dataset
        val stockBlob = FdtBlob.parse(c16s.entries[5].dtBytes) // hw40 variant
        val refRoot = FdtBlob.parse(c16p.entries[0].dtBytes).root // same hw40 0x6018 variant
        val originalRoot = stockBlob.root.deepCopy()
        val changes = ArrayList<Change>()

        // 1. Full endpoint replica: maxed sliders + all profile toggles + shutdown + hmbird + display 175
        val maxChanges = ArrayList<Change>()
        assertTrue(FastChargeEditor.apply(stockBlob, FastChargeEditor.maxed(ds), maxChanges, ds) > 0)
        assertEquals(4, PowerEditor.setShutdownVoltage(stockBlob, PowerEditor.PRODUCT_TARGET_MV, maxChanges, "silicon_p_x24"))
        HmbirdPatcher.apply(stockBlob, maxChanges)
        assertEquals(5, DisplayEditor.overclock(stockBlob, panel, 175, maxChanges, autoDiscover = true))

        val outRoot = FdtBlob.parse(stockBlob.serialize()).root
        val outFrags = outRoot.children.filter { it.child("__overlay__") != null }
        val refFrags = refRoot.children.filter { it.child("__overlay__") != null }
        assertEquals(refFrags.size, outFrags.size, "fragment count matches reference")
        for (k in refFrags.indices) {
            val r = refFrags[k]; val m = outFrags[k]
            assertEquals(targetLabels(refRoot, r), targetLabels(outRoot, m), "fragment labels at $k")
            val (on, op) = flatten(m.child("__overlay__")!!)
            val (rn, rp) = flatten(r.child("__overlay__")!!)
            assertEquals(rn.keys, on.keys, "node paths at fragment $k")
            val localO = localFixOffsets(outRoot, m.name); val localP = localFixOffsets(refRoot, r.name)
            val phO = localPhMap(m.child("__overlay__")!!); val phP = localPhMap(r.child("__overlay__")!!)
            val keys = (op.keys + rp.keys).filter { !it.endsWith("|phandle") }.toSet()
            for (key in keys) {
                val ov = op[key]; val rv = rp[key]
                assertTrue(ov != null && rv != null, "prop presence $key at fragment $k")
                if (key in localO || key in localP) {
                    val oo = localO[key] ?: emptySet(); val po = localP[key] ?: emptySet()
                    val len = maxOf(ov!!.size, rv!!.size)
                    for (off in 0 until len step 4) {
                        val x = if (off + 4 <= ov.size) ov.beU32(off) else -1L
                        val y = if (off + 4 <= rv.size) rv.beU32(off) else -2L
                        if (off in oo || off in po) assertEquals(phO[x], phP[y], "local ph target $key@$off")
                        else assertEquals(y, x, "cell $key@$off")
                    }
                } else assertContentEquals(rv!!, ov!!, "property $key")
            }
        }
        for (p in refRoot.props) if (p.name != "model") assertContentEquals(p.value, outRoot.prop(p.name)!!.value, "root ${p.name}")
        for (p in outRoot.child("__symbols__")?.props ?: emptyList()) {
            assertNotNull(findNodeByPath(outRoot, p.value.decodeToString().trimEnd('\u0000')), "dangling symbol ${p.name}")
        }

        // 2. Re-detect at max, then restore factory -> exact original stock properties and nodes
        val maxDet = FastChargeEditor.detectConfig(stockBlob, ds)
        assertTrue(maxDet.values.values.all { it == FastChargeEditor.MAX_LEVEL })
        assertEquals(ds.toggles.size, maxDet.toggles.size)
        val factory = FastChargeConfig(
            values = ds.controls.associate { it.id to 0 },
            toggles = emptyMap(),
            restoreToggles = ds.toggles.map { it.id }.toSet(),
        )
        FastChargeEditor.apply(stockBlob, factory, ArrayList(), ds)
        val restoredCfg = FastChargeEditor.detectConfig(stockBlob, ds)
        assertTrue(restoredCfg.values.isEmpty() && restoredCfg.toggles.isEmpty(), "restored back to factory detection")
        // Fast-charge + structural content equal stock (timing/display/shutdown were modified by other modules).
        val origProps = allPropsBytes(originalRoot)
        val nowProps = allPropsBytes(stockBlob.root)
        for ((k, v) in origProps) {
            if (k.contains("timing@") || k.contains("panel_backlight") || k.contains("vbat_uv") || k.contains("vbat_charging_uv") || k.contains("chg_shutdown_max") || k.endsWith("deep_spec,uv_thr")) continue
            assertTrue(nowProps[k] != null && nowProps[k]!!.contentEquals(v), "factory property restored: $k")
        }
    }

    @Test
    fun c16ThirdPartyToggleRestoreDoesNotInjectC17PropertiesOrLengths() {
        val c16s = load(c16StockFile) ?: return
        val c16p = load(c16ProdFile) ?: return
        val ds = TuningProfiles.C16_PROFILE.dataset
        val blob = FdtBlob.parse(c16p.entries[0].dtBytes)
        val stockBlob = FdtBlob.parse(c16s.entries[5].dtBytes)

        // Record virqs & ufcs_groups functions bytes; they must NEVER be touched by c16 profile.
        val virqsOrig = findNode(blob.root) { it.name == "oplus,plat_pm8550-groups" }!!.prop("virqs")!!.value.copyOf()
        val ufcsFuncsOrig = findNode(blob.root) { it.name == "oplus,ufcs_groups" }!!.prop("functions")!!.value.copyOf()

        // Lower one normal slider to 0 (factory of c16 profile) -> equals c16 stock value.
        val baseCfg = FastChargeEditor.detectConfig(blob, ds)
        val lowered = FastChargeEditor.withControlLevel(baseCfg, baseCfg, "w_pd_icl", 0, ds)
        FastChargeEditor.apply(blob, lowered, ArrayList(), ds)
        val wP = findNode(blob.root) { it.name == "oplus,wired" }!!.prop("oplus_spec,pd-iclmax-ma")!!.value.beU32()
        val stockWired = findNode(stockBlob.root) { it.name == "oplus,wired" }!!.prop("oplus_spec,pd-iclmax-ma")!!.value.beU32()
        assertEquals(stockWired, wP, "level 0 restores 16.10.500 factory value")
        assertEquals(1600L, wP)
        assertContentEquals(virqsOrig, findNode(blob.root) { it.name == "oplus,plat_pm8550-groups" }!!.prop("virqs")!!.value)
        assertContentEquals(ufcsFuncsOrig, findNode(blob.root) { it.name == "oplus,ufcs_groups" }!!.prop("functions")!!.value)

        // Turn OFF sw_ufcs_clean and sw_pdqc12 via structural restore on c16 profile.
        val cfgOff = FastChargeConfig(
            values = emptyMap(),
            toggles = emptyMap(),
            restoreToggles = setOf("sw_ufcs_clean", "sw_pdqc12"),
        )
        FastChargeEditor.apply(blob, cfgOff, ArrayList(), ds)
        assertTrue(findNode(blob.root) { it.name == "ufcs_oplus_lcf_strategy" } != null, "LCF node rebuilt from c16 stock")
        assertTrue(findNode(blob.root) { it.name == "ufcs_third_lcf_strategy" } != null, "LCF third node rebuilt")
        assertTrue(findNode(blob.root) { it.name == "oplus,wired" && it.prop("oplus,pdqc12v-support") != null } == null, "pdqc12 prop removed")

        for (pn in listOf("oplus,protocol_wait_list", "oplus,ufcs_boot_time_retry", "oplus,ufcs_iot_info_interaction_support")) {
            assertTrue(findNode(blob.root) { it.prop(pn) != null } == null, "$pn must NEVER be injected into c16")
        }
        // Restored toggle now reads off; untouched others stay on.
        val det = FastChargeEditor.detectConfig(blob, ds)
        assertFalse("sw_ufcs_clean" in det.toggles)
        assertFalse("sw_pdqc12" in det.toggles)
        assertTrue("sw_batt_full_time" in det.toggles && "sw_gauge_funcs" in det.toggles)

        // Also c16 profile never contains an op that creates oplus,mm_config:
        assertTrue(ds.structOps.none { o -> o.path.contains("mm_config") || o.valueB64.contains("mm_config") })
        assertFalse(ds.controls.any { it.id == "u_core_arr" })
    }

    // ---- D. Cross-module guards & profile-aware module behaviors ----

    @Test
    fun c16DefaultDisplayRestoreDoesNotAddBacklightPropAndOverclockMatchesProduct175() {
        val c16s = load(c16StockFile) ?: return
        val c16p = load(c16ProdFile) ?: return
        val stockBlob = FdtBlob.parse(c16s.entries[5].dtBytes)
        val ch = ArrayList<Change>()
        assertEquals(3, DisplayEditor.restoreStock(stockBlob, panel, ch, autoDiscover = true, restoreBacklightProp = false))
        assertTrue(ch.isEmpty(), "default on stock c16 with profile restoreBacklightProp=false is a pure no-op")
        for (t in listOf(0)) assertEquals(t, DisplayEditor.currentRefreshHz(stockBlob, panel))

        // Overclock 175 then default -> timings equal stock exactly, no backlight property added.
        val b2 = FdtBlob.parse(c16s.entries[5].dtBytes)
        DisplayEditor.overclock(b2, panel, 175, ArrayList(), autoDiscover = true)
        DisplayEditor.restoreStock(b2, panel, ArrayList(), autoDiscover = true, restoreBacklightProp = false)
        val main = DisplayEditor.activePanel(b2, panel)!!
        assertEquals(listOf("timing@sa_fhd_60", "timing@sa_fhd_120", "timing@oa_fhd_120"), main.child(timings)!!.childNames())
        assertNull(main.prop("oplus,panel_backlight_check_disable"))

        // HMBird inserts only into fragment@15 on c16, idempotently.
        val hb = FdtBlob.parse(c16s.entries[5].dtBytes)
        val hscan = HmbirdPatcher.scan(hb)
        assertEquals(listOf("fragment@15"), hscan.targetFragments)
        val hchanges = ArrayList<Change>()
        assertTrue(HmbirdPatcher.apply(hb, hchanges).applied)
        assertTrue(HmbirdPatcher.apply(hb, ArrayList()).alreadyPresent)
        val fragsWithH = hb.root.children.filter { it.child("__overlay__")?.child("oplus,hmbird") != null }
        assertEquals(listOf("fragment@15"), fragsWithH.map { it.name })
    }

    @Test
    fun foreignArrayLengthMismatchIsRejectedBeforeAnyMutation() {
        val c17s = load(c17StockFile) ?: return
        val blob = FdtBlob.parse(c17s.entries[2].dtBytes)
        // Corrupt an array target's length (w_fcc fccmax-ma-lv) to simulate a foreign table shape.
        val wired = findNode(blob.root) { it.name == "oplus,wired" }!!
        val fcc = wired.prop("oplus_spec,fccmax-ma-lv")!!
        val origSize = fcc.value.size
        fcc.value = ByteArray(origSize + 4) { 0 }
        val before = allPropsBytes(blob.root)
        val thrown = runCatching { FastChargeEditor.apply(blob, FastChargeConfig(mapOf("w_fcc" to 1, "w_pd_icl" to 1)), ArrayList(), TuningProfiles.C17_PROFILE.dataset) }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException, "foreign length mismatch must throw IllegalArgumentException: $thrown")
        val after = allPropsBytes(blob.root)
        // Even sibling w_pd_icl in the same config must NOT have been mutated before rejection.
        assertEquals(before.keys, after.keys)
        for ((k, v) in before) assertContentEquals(v, after[k]!!, "no partial mutation for $k")
    }
}
