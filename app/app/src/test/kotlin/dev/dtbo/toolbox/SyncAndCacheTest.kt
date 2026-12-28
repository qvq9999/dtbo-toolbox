package dev.dtbo.toolbox

import dev.dtbo.core.EntryEquivalence
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.FastChargeEditor
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.ImageLineageDetector
import dev.dtbo.core.TuningProfiles
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cached parsed entries and default-on sibling sync behaviour. */
class SyncAndCacheTest {
    private val c16File = File("../../gt7pro16.10.500版本dtbo.img")
    private val panel = dev.dtbo.core.DisplayEditor.PANEL_AB849_A0022

    @Test
    fun loadFromBytesCachesParsedEntriesAndReusesThem() {
        org.junit.Assume.assumeTrue("Missing fixture: ${c16File.name}", c16File.isFile)
        val img = Engine.loadFromBytes("c16.img", c16File.readBytes())
        assertEquals(img.image.entries.size, img.blobs.size)
        for (i in img.blobs.indices) assertSame("entry #$i blob must be cached", img.blobs[i], img.blob(i))
        assertEquals(img.assessment, ImageLineageDetector.assess(img.image, img.blobs))
        assertTrue(Engine.entrySummary(img, 5).contains("0x6018"))
    }

    @Test
    fun defaultSyncAppliesAllMaxedOptionsToBothEquivalentEntries() {
        org.junit.Assume.assumeTrue("Missing fixture: ${c16File.name}", c16File.isFile)
        val img = Engine.loadFromBytes("c16.img", c16File.readBytes())
        val profile = TuningProfiles.C16_PROFILE
        assertTrue("default sync eligibility for #5/#4", EntryEquivalence.equivalent(img.blob(5), img.blob(4)))

        val cfg = FastChargeEditor.maxed(profile.dataset)
        val plan = Engine.buildPlan(
            img, 5, false, 2800, 175, panel, "silicon_p_x24", cfg, profile, listOf(4),
        )
        assertTrue(plan.changes.isNotEmpty())
        val out = dev.dtbo.core.DtboImage.parse(plan.patchedDtbo).entries
        for (i in out.indices) {
            if (i == 4 || i == 5) {
                assertTrue("synced entry #$i must differ", !out[i].dtBytes.contentEquals(img.image.entries[i].dtBytes))
            } else {
                assertArrayEquals("untouched entry #$i", img.image.entries[i].dtBytes, out[i].dtBytes)
            }
        }
        for (i in listOf(4, 5)) {
            val det = FastChargeEditor.detectConfig(FdtBlob.parse(out[i].dtBytes), profile.dataset)
            assertEquals("entry #$i controls at endpoint", profile.dataset.controls.size, det.values.size)
            assertEquals("entry #$i toggles on", profile.dataset.toggles.size, det.toggles.size)
        }
    }

    @Test
    fun syncSwitchStateDefaultsAndOverrideFollowEquivalence() {
        assertTrue("equivalent pair defaults ON", effectiveSiblingSync(true, null))
        assertTrue("equivalent pair can be switched OFF", !effectiveSiblingSync(true, false))
        assertTrue("non-equivalent pair defaults OFF", !effectiveSiblingSync(false, null))
        assertTrue("non-equivalent pair can be switched ON", effectiveSiblingSync(false, true))
    }

    @Test
    fun nonEquivalentSiblingStillSyncsWhenUserEnables() {
        org.junit.Assume.assumeTrue("Missing fixture: ${c16File.name}", c16File.isFile)
        val img = Engine.loadFromBytes("c16.img", c16File.readBytes())
        // Simulate a hand-modified entry #5 (e.g. device-exported image with one entry differing).
        val edited = FdtBlob.parse(img.image.entries[5].dtBytes)
        val wired = edited.root.walk().map { it.second }.first { it.name == "oplus,wired" }
        val pd = wired.prop("oplus_spec,pd-iclmax-ma")!!
        pd.value = byteArrayOf(0, 0, 6, 0x50) // 1600 -> 1616 (distinct from stock and sibling)
        assertTrue("modified entry must be reported non-equivalent", !EntryEquivalence.equivalent(edited, img.blob(4)))

        val modified = img.copy(blobs = img.blobs.mapIndexed { i, b -> if (i == 5) edited else b })
        val profile = TuningProfiles.C16_PROFILE
        val plan = Engine.buildPlan(
            modified, 5, false, null, 0, panel, "silicon_p_x24",
            FastChargeConfig(mapOf("w_pd_icl" to 1)), profile, listOf(4),
        )
        assertTrue(plan.changes.isNotEmpty())
        val out = dev.dtbo.core.DtboImage.parse(plan.patchedDtbo).entries
        for (i in out.indices) {
            if (i == 4 || i == 5) {
                assertTrue("synced entry #$i must differ", !out[i].dtBytes.contentEquals(modified.image.entries[i].dtBytes))
            } else {
                assertArrayEquals("untouched entry #$i", modified.image.entries[i].dtBytes, out[i].dtBytes)
            }
        }
        val spec = FastChargeEditor.control("w_pd_icl", profile.dataset)!!
        assertEquals("entry #5 level", 1, FastChargeEditor.currentLevel(FdtBlob.parse(out[5].dtBytes), spec, profile.dataset))
        assertEquals("entry #4 level", 1, FastChargeEditor.currentLevel(FdtBlob.parse(out[4].dtBytes), spec, profile.dataset))
    }
}
