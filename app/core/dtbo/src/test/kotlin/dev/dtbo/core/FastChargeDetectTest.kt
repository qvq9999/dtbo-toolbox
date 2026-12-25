package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FastChargeDetectTest {
    private val realFile = File("../../../analysis/device/real-dtbo-a.img")
    private val productFile = File("../../../dtbo_c17第三方成品_.img")
    private val runtimePanel = DisplayEditor.PANEL_AB849_A0022

    private fun read(file: File): FdtBlob? = if (file.exists()) FdtBlob.parse(DtboImage.parse(file.readBytes()).entries[2].dtBytes) else null

    @Test
    fun productImageCurrentStateReadsBackAsFullEndpoint() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val cfg = FastChargeEditor.detectConfig(blob)
        assertEquals(FastChargeEditor.controls.size, cfg.values.size)
        assertTrue(cfg.values.values.all { it == FastChargeEditor.MAX_LEVEL })
        assertEquals(FastChargeEditor.toggles.size, cfg.toggles.size)
        assertTrue(cfg.toggles.values.all { it })
        assertEquals(175, DisplayEditor.currentRefreshHz(blob, runtimePanel))
    }

    @Test
    fun stockImageCurrentStateIsUntouched() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        val blob = read(realFile) ?: return
        val cfg = FastChargeEditor.detectConfig(blob)
        assertTrue(cfg.values.isEmpty())
        assertTrue(cfg.toggles.isEmpty())
        assertEquals(0, DisplayEditor.currentRefreshHz(blob, runtimePanel))
    }

    @Test
    fun maxedOnProductImageIsNoOp() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val before = blob.serialize()
        val changes = ArrayList<Change>()
        val n = FastChargeEditor.apply(blob, FastChargeConfig.maxed(), changes)
        assertEquals(0, n)
        assertTrue(changes.isEmpty())
        assertContentEquals(before, blob.serialize())
    }

    @Test
    fun detectedConfigOnProductImageIsNoOp() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val cfg = FastChargeEditor.detectConfig(blob)
        val before = blob.serialize()
        val changes = ArrayList<Change>()
        val n = FastChargeEditor.apply(blob, cfg, changes)
        assertEquals(0, n)
        assertTrue(changes.isEmpty())
        assertContentEquals(before, blob.serialize())
    }

    @Test
    fun overclockOnProductImageIsNoOp() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val before = blob.serialize()
        val changes = ArrayList<Change>()
        val n = DisplayEditor.overclock(blob, runtimePanel, 175, changes, autoDiscover = true)
        assertEquals(5, n)
        assertTrue(changes.isEmpty())
        assertContentEquals(before, blob.serialize())
    }

    @Test
    fun partialLevelReadsBackFromStockEdit() {
        assumeTrue("real c17 fixture absent: $realFile", realFile.exists())
        val blob = read(realFile) ?: return
        val changes = ArrayList<Change>()
        FastChargeEditor.apply(blob, FastChargeConfig(mapOf("w_pd_icl" to 1)), changes)
        val values = FastChargeEditor.currentValues(blob)
        assertEquals(1, values["w_pd_icl"])
    }

    @Test
    fun loweringALevelOnProductImageIsReportedAndApplied() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val baseline = FastChargeEditor.detectConfig(blob)
        val edited = baseline.copy(values = baseline.values + ("w_pd_icl" to 2))
        val changes = ArrayList<Change>()
        val n = FastChargeEditor.apply(blob, edited, changes)
        assertTrue(n > 0)
        assertEquals(1, changes.size)
        assertEquals("level:w_pd_icl", changes[0].property)
        assertEquals("高档", changes[0].oldValue)
        assertTrue(changes[0].newValue.startsWith("中档"), changes[0].newValue)
        // Every control reads back exactly the absolute level it was set to.
        for (c in FastChargeEditor.controls) {
            assertEquals(if (c.id == "w_pd_icl") 2 else FastChargeEditor.MAX_LEVEL, FastChargeEditor.currentLevel(blob, c), c.id)
        }
        val redetected = FastChargeEditor.detectConfig(blob)
        assertEquals(2, redetected.values["w_pd_icl"])
        assertEquals(FastChargeEditor.controls.size, redetected.values.size)
        assertEquals(baseline.toggles, redetected.toggles)
        // The same selection is idempotent.
        val before = blob.serialize()
        val again = ArrayList<Change>()
        assertEquals(0, FastChargeEditor.apply(blob, edited, again))
        assertTrue(again.isEmpty())
        assertContentEquals(before, blob.serialize())
    }

    @Test
    fun explicitFactoryLevelRevertsAProductControl() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val blob = read(productFile) ?: return
        val baseline = FastChargeEditor.detectConfig(blob)
        val reverted = baseline.copy(values = baseline.values + ("w_pd_icl" to 0))
        val changes = ArrayList<Change>()
        val n = FastChargeEditor.apply(blob, reverted, changes)
        assertTrue(n > 0)
        assertEquals(1, changes.size)
        assertEquals("level:w_pd_icl", changes[0].property)
        assertEquals("高档", changes[0].oldValue)
        assertTrue(changes[0].newValue.startsWith("原厂"), changes[0].newValue)
        for (c in FastChargeEditor.controls) {
            assertEquals(if (c.id == "w_pd_icl") 0 else FastChargeEditor.MAX_LEVEL, FastChargeEditor.currentLevel(blob, c), c.id)
        }
        val redetected = FastChargeEditor.detectConfig(blob)
        assertTrue("w_pd_icl" !in redetected.values, "level 0 is reported as absent")
        assertEquals(FastChargeEditor.controls.size - 1, redetected.values.size)
    }

    @Test
    fun everyControlRoundTripsEachLowerLevelFromProductImage() {
        assumeTrue("product reference absent: $productFile", productFile.exists())
        val baseline = FastChargeEditor.detectConfig(read(productFile) ?: return)
        for (level in 0..2) {
            val blob = read(productFile) ?: return
            val cfg = baseline.copy(values = baseline.values.mapValues { level })
            val changes = ArrayList<Change>()
            FastChargeEditor.apply(blob, cfg, changes)
            for (c in FastChargeEditor.controls) {
                assertEquals(level, FastChargeEditor.currentLevel(blob, c), "level $level did not round-trip for ${c.id}")
            }
        }
    }
}
