package dev.dtbo.toolbox

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Payload preparation operates on local bytes and never opens a device. */
class FlashPayloadTest {
    private val productFile = File("../../dtbo_c17第三方成品_.img")
    private val demoFile = File("../demo-fixture.img")

    @Test
    fun stockAndThirdPartyImagesFromBothGenerationsKeepAllBytes() {
        val files = listOf(productFile, File("../../gt7pro16.10.500版本dtbo.img"),
            File("../../GT7PRO16系统第三方修改版.img"), File("../../analysis/device/real-dtbo-a.img"))
        org.junit.Assume.assumeTrue("Missing c16/c17 fixtures", files.all { it.isFile })
        for (file in files) {
            val raw = file.readBytes()
            assertTrue(validateFlashDtbo(raw) > 0)
            assertSame(raw, prepareDtboForPartition(raw, 25165824))
        }
    }

    @Test
    fun unsignedImageCanBeWrittenAsIsOrZeroPadded() {
        org.junit.Assume.assumeTrue("Missing demo fixture", demoFile.isFile)
        val raw = demoFile.readBytes()
        val loaded = Engine.loadFromBytes("demo.img", raw)
        assertNull("fixture is unsigned", loaded.avb)
        assertEquals(loaded.image.entries.size, validateFlashDtbo(raw))
        assertSame(raw, prepareDtboForPartition(raw, raw.size))
        val padded = prepareDtboForPartition(raw, 25165824)
        assertEquals(25165824, padded.size)
        assertArrayEquals(raw, padded.copyOf(raw.size))
        assertTrue((raw.size until padded.size).all { padded[it] == 0.toByte() })
    }

    @Test
    fun oversizeImageAndNonDtboAreRejected() {
        org.junit.Assume.assumeTrue("Missing demo fixture", demoFile.isFile)
        val raw = demoFile.readBytes()
        val tooSmall = assertThrows(IllegalArgumentException::class.java) { prepareDtboForPartition(raw, raw.size - 1) }
        assertTrue(tooSmall.message!!.contains("大小"))
        assertThrows(Exception::class.java) { prepareDtboForPartition(ByteArray(4096) { 0x5a }, 25165824) }
    }
}
