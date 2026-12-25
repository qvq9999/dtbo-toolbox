package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Purpose groups are a UI/bulk-selection layer only: every control keeps its own endpoint data. */
class FastChargeGroupTest {
    private val realFile = File("../../../analysis/device/real-dtbo-a.img")
    private val productFile = File("../../../dtbo_c17第三方成品_.img")

    private fun read(file: File): FdtBlob? = if (file.exists()) FdtBlob.parse(DtboImage.parse(file.readBytes()).entries[2].dtBytes) else null

    @Test
    fun groupsCoverEveryControlExactlyOnceInItsOwnTab() {
        val all = FastChargeEditor.groups.flatMap { it.controlIds }
        assertEquals(FastChargeEditor.controls.size, all.size, "no control duplicated or dropped")
        assertEquals(FastChargeEditor.controls.map { it.id }.toSet(), all.toSet())
        assertEquals(FastChargeEditor.groups.size, FastChargeEditor.groups.map { it.id }.toSet().size)
        assertEquals(15, FastChargeEditor.groups.size)
        for (g in FastChargeEditor.groups) {
            assertTrue(g.controlIds.size >= 2, "${g.id} should stay a real group, not a single control")
            for (id in g.controlIds) {
                val c = FastChargeEditor.control(id) ?: error("unknown control $id")
                assertEquals(g.tab, c.tab, "$id grouped under the wrong tab")
            }
        }
    }

    @Test
    fun groupLevelSynchronisesMembersAndIndividualOverrideMakesItMixed() {
        val g = FastChargeEditor.groups.first { it.id == "wired_current" }
        val empty = FastChargeConfig()
        var cfg = FastChargeEditor.withGroupLevel(empty, empty, g.id, 2)
        assertTrue(g.controlIds.all { cfg.values[it] == 2 })
        assertTrue(FastChargeEditor.controls.filter { it.id !in g.controlIds }.all { cfg.values[it.id] == null })
        assertEquals(2, FastChargeEditor.commonLevel(g, cfg.values))

        cfg = FastChargeEditor.withControlLevel(cfg, empty, g.controlIds.first(), 1)
        assertNull(FastChargeEditor.commonLevel(g, cfg.values), "one individual override makes the group mixed")

        cfg = FastChargeEditor.withGroupLevel(cfg, empty, g.id, 0)
        assertTrue(g.controlIds.none { cfg.values.containsKey(it) }, "factory level removes keys when baseline is factory")
        assertEquals(0, FastChargeEditor.commonLevel(g, cfg.values))
    }

    @Test
    fun allGroupsAtMaximumEqualTheProductMaxedConfiguration() {
        val empty = FastChargeConfig()
        var cfg = empty
        for (g in FastChargeEditor.groups) cfg = FastChargeEditor.withGroupLevel(cfg, empty, g.id, FastChargeEditor.MAX_LEVEL)
        assertEquals(FastChargeConfig.maxed().values, cfg.values)
        assertEquals(FastChargeEditor.controls.size, cfg.values.size)
    }

    @Test
    fun loweringAGroupOnProductImageAppliesOnlyThatGroupAndRoundTrips() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val baseline = FastChargeEditor.detectConfig(blob)
        val g = FastChargeEditor.groups.first { it.id == "battery_temp" }
        val edited = FastChargeEditor.withGroupLevel(baseline, baseline, g.id, 1)
        assertTrue(g.controlIds.all { edited.values[it] == 1 })
        assertTrue(FastChargeEditor.controls.filter { it.id !in g.controlIds }.all { edited.values[it.id] == FastChargeEditor.MAX_LEVEL })

        val changes = ArrayList<Change>()
        assertTrue(FastChargeEditor.apply(blob, edited, changes) > 0)
        assertEquals(g.controlIds.size, changes.size)
        assertTrue(changes.all { it.property.startsWith("level:") && it.oldValue == "高档" && it.newValue.startsWith("低档") })
        for (c in FastChargeEditor.controls) {
            assertEquals(if (c.id in g.controlIds) 1 else FastChargeEditor.MAX_LEVEL, FastChargeEditor.currentLevel(blob, c), c.id)
        }
        // Returning the whole group to the top restores the untouched product baseline.
        assertEquals(baseline, FastChargeEditor.withGroupLevel(edited, baseline, g.id, FastChargeEditor.MAX_LEVEL))
    }
}
