package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Guards for the Kotlin-only performance optimizations (byte-identical output & sync equivalence). */
class PerformanceOptimizationTest {
    private val c16 = File("../../../gt7pro16.10.500版本dtbo.img")
    private val c17 = File("../../../analysis/device/real-dtbo-a.img")

    private fun blob(file: File, idx: Int): FdtBlob =
        FdtBlob.parse(DtboImage.parse(file.readBytes()).entries[idx].dtBytes)

    @Test
    fun serializationOptimizationIsByteIdenticalToGoldenBytes() {
        assumeTrue("c16 fixture absent", c16.isFile)
        assumeTrue("c17 fixture absent", c17.isFile)
        // SHA-256 of FdtBlob.parse(entry).serialize() recorded BEFORE ArrayList<Byte> -> ByteArrayOutputStream.
        val golden = mapOf(
            "c16#5" to Triple(c16, 5, "08dc181215aa9b514f372079ed53327ac200c714b269c8439ccd3a3e01522cbd"),
            "c16#4" to Triple(c16, 4, "62639222b45c2c428e793c733763af8c37a9a5bbe8b5e1e0b4895605e1812109"),
            "c17#2" to Triple(c17, 2, "831b833116e15e44b45f04d7ac64415709df9f8906417ee1533ce65f37fff158"),
        )
        for ((label, triple) in golden) {
            val (file, idx, expected) = triple
            val bytes = blob(file, idx).serialize()
            assertEquals(expected, sha256Hex(bytes), "$label serialized FDT must stay byte-identical")
            // Re-parsing and re-serializing remains canonical/idempotent.
            assertEquals(expected, sha256Hex(FdtBlob.parse(bytes).serialize()), "$label canonical round-trip")
        }
    }

    @Test
    fun siblingEntryEquivalenceGuardMatchesOnlySameVariantPairs() {
        assumeTrue("c16 fixture absent", c16.isFile)
        assumeTrue("c17 fixture absent", c17.isFile)
        val c16Img = DtboImage.parse(c16.readBytes())
        val c17Img = DtboImage.parse(c17.readBytes())
        assertTrue(EntryEquivalence.equivalent(blob(c16, 5), blob(c16, 4)), "c16 hw40 vs hw8 same project")
        assertTrue(EntryEquivalence.equivalent(blob(c17, 2), blob(c17, 4)), "c17 hw40 vs hw8 same project")
        assertFalse(EntryEquivalence.equivalent(blob(c16, 5), blob(c16, 0)), "different project must not sync")
        assertFalse(EntryEquivalence.equivalent(blob(c16, 5), blob(c17, 2)), "different lineage must not sync")
        // Assessment computed from cached blobs equals standalone assessment.
        val blobs = c16Img.entries.map { FdtBlob.parse(it.dtBytes) }
        assertEquals(ImageLineageDetector.assess(c16Img), ImageLineageDetector.assess(c16Img, blobs))
    }
}
