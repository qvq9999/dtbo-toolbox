package dev.dtbo.core

import java.io.File
import java.util.Base64
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression oracle: starting from the original c17 image, all ModifyPage controls at their
 * product endpoint must reproduce the third-party reference entry #2 overlay content on every
 * non-phandle property/node/structural delta. Non-target entries, attachments and AVB are
 * intentionally outside this comparison (the app re-signs valid AVB and keeps other entries intact).
 */
class ProductReplicaParityTest {
    private val realFile = File("../../../analysis/device/real-dtbo-a.img")
    private val productFile = File("../../../dtbo_c17第三方成品_.img")
    private val idx = 2
    private val runtimePanel = DisplayEditor.PANEL_AB849_A0022

    private fun load(file: File): DtboImage? = if (file.exists()) DtboImage.parse(file.readBytes()) else null

    private fun segParts(seg: String): Pair<String, Int> {
        val i = seg.lastIndexOf('#')
        if (i >= 0) {
            val idx = seg.substring(i + 1).toIntOrNull()
            if (idx != null && idx >= 0) return seg.substring(0, i) to idx
        }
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
            for (p in n.props) props[rel + "|" + p.name] = p.value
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

    private fun findNodeByPath(root: FdtNode, pathStr: String): FdtNode? {
        var cur: FdtNode? = root
        for (part in pathStr.split('/')) {
            if (part.isEmpty()) continue
            cur = cur?.children?.firstOrNull { it.name == part } ?: return null
        }
        return cur
    }

    private fun localFixOffsets(root: FdtNode, fragName: String): Map<String, Set<Int>> {
        val lf = root.child("__local_fixups__") ?: return emptyMap()
        val lfFrag = lf.children.firstOrNull { it.name == fragName } ?: return emptyMap()
        val overlay = lfFrag.child("__overlay__") ?: return emptyMap()
        val out = HashMap<String, MutableSet<Int>>()
        fun visit(n: FdtNode, rel: String) {
            for (p in n.props) {
                val key = rel + "|" + p.name
                for (off in p.value.u32s()) out.getOrPut(key) { HashSet() }.add(off.toInt())
            }
            for ((c, seg) in childSegments(n)) visit(c, if (rel.isEmpty()) seg else "$rel/$seg")
        }
        visit(overlay, "")
        return out
    }

    private fun targetLabels(root: FdtNode, frag: FdtNode): Set<String> {
        val fx = root.child("__fixups__") ?: return emptySet()
        val prefix = "/${frag.name}:target:"
        return fx.props.filter { p ->
            p.value.decodeToString().trimEnd('\u0000').split('\u0000').any { it.startsWith(prefix) }
        }.map { it.name }.toSet()
    }

    private fun fragments(root: FdtNode): List<FdtNode> = root.children.filter { it.child("__overlay__") != null }

    @Test
    fun allControlsMaxedReproduceReferenceOverlaySemantics() {
        assumeTrue("stock c17 fixture absent: $realFile", realFile.exists())
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val stock = load(realFile) ?: return
        val product = load(productFile) ?: return
        val blob = FdtBlob.parse(stock.entries[idx].dtBytes)
        val originalBytes = stock.entries[idx].dtBytes
        val changes = ArrayList<Change>()

        assertEquals(0, FastChargeEditor.apply(blob, FastChargeConfig(), changes), "untouched config writes nothing")
        val before = blob.serialize()

        val rejected = runCatching {
            FastChargeEditor.apply(blob, FastChargeConfig(mapOf("w_pd_icl" to 9999)), changes)
        }
        assertTrue(rejected.isFailure, "out-of-range input must be rejected")
        assertContentEquals(before, blob.serialize(), "rejected config must not mutate blob")

        val maxChanges = ArrayList<Change>()
        val n = FastChargeEditor.apply(blob, FastChargeConfig.maxed(), maxChanges)
        assertTrue(n > 0)
        assertEquals(4, PowerEditor.setShutdownVoltage(blob, PowerEditor.PRODUCT_TARGET_MV, maxChanges, "silicon_p_x24"))
        assertEquals(5, DisplayEditor.overclock(blob, runtimePanel, 175, maxChanges, autoDiscover = true))

        val outRoot = FdtBlob.parse(blob.serialize()).root
        val refRoot = FdtBlob.parse(product.entries[idx].dtBytes).root
        val outFrags = outRoot.children.filter { it.child("__overlay__") != null }
        val refFrags = refRoot.children.filter { it.child("__overlay__") != null }
        assertEquals(refFrags.size, outFrags.size, "fragment count after removing modem_pas must match reference")

        // Output preserves stock fragment order minus removed modem_pas; reference order matches 1:1.
        for (k in refFrags.indices) {
            val r = refFrags[k]
            val match = outFrags[k]
            assertEquals(targetLabels(refRoot, r), targetLabels(outRoot, match), "fragment target labels at index $k")
            val (on, op) = flatten(match.child("__overlay__")!!)
            val (rn, rp) = flatten(r.child("__overlay__")!!)
            assertEquals(rn.keys, on.keys, "overlay node paths for ${r.name}")
            val localO = localFixOffsets(outRoot, match.name); val localP = localFixOffsets(refRoot, r.name)
            val phO = localPhMap(match.child("__overlay__")!!); val phP = localPhMap(r.child("__overlay__")!!)
            val keysO = op.keys.filter { it.substringAfterLast('|') != "phandle" }.toSet()
            val keysR = rp.keys.filter { it.substringAfterLast('|') != "phandle" }.toSet()
            assertEquals(keysR, keysO, "overlay property names for ${r.name}")
            for (key in keysR) {
                val ov = op[key]!!; val rv = rp[key]!!
                if (key in localO || key in localP) {
                    val offO = localO[key] ?: emptySet(); val offP = localP[key] ?: emptySet()
                    val len = maxOf(ov.size, rv.size)
                    for (off in 0 until len step 4) {
                        val x = if (off + 4 <= ov.size) ov.beU32(off) else -1L
                        val y = if (off + 4 <= rv.size) rv.beU32(off) else -2L
                        if (off in offO || off in offP) assertEquals(phO[x], phP[y], "local phandle target $key@$off")
                        else assertEquals(y, x, "cell $key@$off")
                    }
                } else assertContentEquals(rv, ov, "property $key in ${r.name}")
            }
        }
        // Root non-model properties stay identical; model tag (jzmod) is intentionally not forged.
        for (p in refRoot.props) if (p.name != "model") assertContentEquals(p.value, outRoot.prop(p.name)!!.value, "root ${p.name}")
        // Zero dangling symbols/fixups/local fixups after structural removals.
        for (p in outRoot.child("__symbols__")!!.props) {
            assertTrue(findNodeByPath(outRoot, p.value.decodeToString().trimEnd('\u0000')) != null, "dangling symbol ${p.name}")
        }
        for (p in outRoot.child("__fixups__")!!.props) {
            for (entry in p.value.decodeToString().trimEnd('\u0000').split('\u0000').filter { it.isNotEmpty() }) {
                val c = entry.split(':')
                assertTrue(findNodeByPath(outRoot, c[0]) != null, "dangling fixup $entry")
                if (c.size >= 3) {
                    val tp = findNodeByPath(outRoot, c[0])!!.prop(c[1])
                    assertTrue(tp != null && c[2].toIntOrNull() != null && c[2].toInt() + 4 <= tp.value.size, "invalid fixup $entry")
                }
            }
        }
        println("PARITY_ORACLE fragments=${refFrags.size} controls=${FastChargeEditor.controls.size} toggles=${FastChargeEditor.toggles.size} nonPhandleDiffs=0 danglingRefs=0")
    }

    @Test
    fun coarseLevelStaysBetweenFactoryAndProductEndpoints() {
        assumeTrue("stock c17 fixture absent: $realFile", realFile.exists())
        assertEquals(4, FastChargeEditor.LEVEL_COUNT)
        assertTrue(FastChargeEditor.controls.size > 40)
        val stock = load(realFile) ?: return
        val blob = FdtBlob.parse(stock.entries[idx].dtBytes)
        val changes = ArrayList<Change>()
        FastChargeEditor.apply(blob, FastChargeConfig(mapOf("w_pd_icl" to 1)), changes)
        assertEquals(1, changes.size, "one compact change summary per control")
        assertEquals("level:w_pd_icl", changes[0].property)
        val wired = blob.root.walk().first { it.second.name == "oplus,wired" }.second
        val pd = wired.prop("oplus_spec,pd-iclmax-ma")!!.value.beU32()
        assertTrue(pd > 1600L && pd < 3000L, "level 1 interpolates between factory and product")
        assertEquals(pd, wired.prop("oplus_spec,qc-iclmax-ma")!!.value.beU32())
        // Untouched controls stay factory; structural switches stay off.
        assertEquals(500L, wired.prop("oplus_spec,non-standard-ibatmax-ma")!!.value.beU32())
        assertFalse(wired.prop("oplus,pdqc12v-support") != null)
        val ufcs = blob.root.walk().first { it.second.name == "oplus,ufcs_charge" }.second
        assertEquals(10900L, ufcs.prop("oplus,curr_max_ma")!!.value.beU32(), "untouched groups stay factory")
        assertFalse(FastChargeEditor.isValidControlLevel("w_pd_icl", 4))
    }
}
