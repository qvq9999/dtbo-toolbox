package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Turning a fast-charge structural switch OFF must rebuild the exact factory structure from the
 * embedded recipes — not merely stop re-applying what an already-applied baseline carried.
 */
class FastChargeRestoreTest {
    private val stockFile = File("../../../analysis/device/real-dtbo-a.img")
    private val productFile = File("../../../dtbo_c17第三方成品_.img")

    private fun entryBytes(file: File): ByteArray = DtboImage.parse(file.readBytes()).entries[2].dtBytes
    private fun blob(file: File): FdtBlob = FdtBlob.parse(entryBytes(file))

    private fun factoryConfig(): FastChargeConfig = FastChargeConfig(
        values = FastChargeEditor.controls.associate { it.id to 0 },
        toggles = emptyMap(),
        restoreToggles = FastChargeEditor.toggles.map { it.id }.toSet(),
    )

    private fun danglingRefs(root: FdtNode): List<String> {
        fun resolve(path: String): FdtNode? {
            var cur: FdtNode? = root
            for (p in path.split('/').filter { it.isNotEmpty() }) { cur = cur?.child(p) ?: return null }
            return cur
        }
        val bad = ArrayList<String>()
        root.child("__symbols__")?.props?.forEach { p ->
            if (resolve(p.value.decodeToString().trimEnd('\u0000')) == null) bad.add("symbol ${p.name}")
        }
        root.child("__fixups__")?.props?.forEach { p ->
            for (e in p.value.decodeToString().trimEnd('\u0000').split('\u0000').filter { it.isNotEmpty() }) {
                val c = e.split(':')
                val n = resolve(c[0]) ?: run { bad.add("fixup $e"); return@forEach }
                if (c.size >= 3) {
                    val tp = n.prop(c[1]) ?: run { bad.add("fixup $e"); return@forEach }
                    val off = c[2].toIntOrNull() ?: -1
                    if (off < 0 || off + 4 > tp.value.size) bad.add("fixup $e")
                }
            }
        }
        return bad
    }

    @Test
    fun maxedThenFactoryRestoresStockEntryByteForByte() {
        assumeTrue("stock fixture absent", stockFile.exists())
        val reference = FdtBlob.parse(entryBytes(stockFile)).serialize()

        val blob = blob(stockFile)
        val changes = ArrayList<Change>()
        assertTrue(FastChargeEditor.apply(blob, FastChargeConfig.maxed(), changes) > 0, "maxed must apply")
        // Sanity: after maxed it is no longer stock.
        assertTrue(!blob.serialize().contentEquals(reference), "maxed must differ from stock")

        val revert = ArrayList<Change>()
        FastChargeEditor.apply(blob, factoryConfig(), revert)
        assertContentEquals(reference, blob.serialize(), "all switches back to factory must equal stock bytes")
        assertTrue(revert.isNotEmpty())
    }

    @Test
    fun factoryRestoreIsIdempotent() {
        assumeTrue("stock fixture absent", stockFile.exists())
        val blob = blob(stockFile)
        FastChargeEditor.apply(blob, FastChargeConfig.maxed(), ArrayList())
        FastChargeEditor.apply(blob, factoryConfig(), ArrayList())
        val once = blob.serialize()
        val second = FastChargeEditor.apply(blob, factoryConfig(), ArrayList())
        assertEquals(0, second, "a second factory restore is a no-op")
        assertContentEquals(once, blob.serialize())
    }

    @Test
    fun productImageFastChargeRestoreReturnsToFactoryDetectionAndFragmentCount() {
        assumeTrue("product fixture absent", productFile.exists())
        assumeTrue("stock fixture absent", stockFile.exists())
        val stockFragCount = FdtBlob.parse(entryBytes(stockFile)).root.children.count { it.child("__overlay__") != null }

        val blob = blob(productFile)
        val baseline = FastChargeEditor.detectConfig(blob)
        assertEquals(FastChargeEditor.toggles.size, baseline.toggles.size)
        val cfg = baseline.copy(
            values = FastChargeEditor.controls.associate { it.id to 0 },
            toggles = emptyMap(),
            restoreToggles = FastChargeEditor.toggles.map { it.id }.toSet(),
        )
        FastChargeEditor.apply(blob, cfg, ArrayList())

        val detected = FastChargeEditor.detectConfig(blob)
        assertTrue(detected.values.isEmpty(), "all fast-charge levels must read back factory")
        assertTrue(detected.toggles.isEmpty(), "all structural switches must read back off")
        assertEquals(stockFragCount, blob.root.children.count { it.child("__overlay__") != null }, "modem_pas fragment must be rebuilt")

        val root = FdtBlob.parse(blob.serialize()).root
        assertTrue(danglingRefs(root).isEmpty(), "no dangling refs after restore: ${danglingRefs(root).take(5)}")
        // Region phandles must be reassigned if the source reused them (product uses 0x42/0x43).
        val phandles = ArrayList<Long>()
        fun collect(n: FdtNode) { for (p in n.props) if (p.name == "phandle" && p.value.size == 4) phandles.add(p.value.beU32()); for (c in n.children) collect(c) }
        collect(root)
        assertEquals(phandles.size, phandles.toSet().size, "phandles must stay unique after restore")
        // The restored fragment must actually target modem_pas (renumbering-safe rebase).
        val hasModemPas = root.children.any { f ->
            f.child("__overlay__") != null && run {
                val fx = root.child("__fixups__")
                fx != null && fx.props.any { p ->
                    p.name == "modem_pas" && p.value.decodeToString().trimEnd('\u0000')
                        .split('\u0000').any { it.startsWith("/${f.name}:target:") }
                }
            }
        }
        assertTrue(hasModemPas, "a modem_pas fragment must exist after restore")
        assertNotNull(root.child("__symbols__")?.prop("mpss_mem"), "mpss_mem symbol must be restored")
        assertNotNull(root.child("__symbols__")?.prop("dsm_partition_2_mem"))
    }

    @Test
    fun restoringOneToggleOnProductLeavesOthersApplied() {
        assumeTrue("product fixture absent", productFile.exists())
        val blob = blob(productFile)
        val baseline = FastChargeEditor.detectConfig(blob)
        val id = "sw_ufcs_clean"
        val cfg = baseline.copy(
            toggles = baseline.toggles - id,
            restoreToggles = setOf(id),
        )
        FastChargeEditor.apply(blob, cfg, ArrayList())
        val detected = FastChargeEditor.detectConfig(blob)
        assertTrue(id !in detected.toggles, "restored toggle must read back off")
        for (t in FastChargeEditor.toggles) if (t.id != id) {
            assertTrue(t.id in detected.toggles, "other switches stay applied: ${t.id}")
        }
    }
}
