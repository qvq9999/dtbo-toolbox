package dev.dtbo.toolbox

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flashing accepts any structurally valid DTBO, with or without a valid AVB signature. */
class FlashPayloadTest {
    private val productFile = File("../../dtbo_c17第三方成品_.img")
    private val demoFile = File("../../demo-fixture.img")

    @Test
    fun finishedImageWithInvalidAvbIsAcceptedAsFlashPayload() {
        if (!productFile.isFile) return
        val raw = productFile.readBytes()
        val loaded = Engine.loadFromBytes("finished.img", raw)
        assertEquals(6, loaded.image.entries.size)
        val payload = prepareDtboForPartition(raw, raw.size)
        assertArrayEquals(raw, payload)
    }

    @Test
    fun unsignedShortDtboIsZeroPaddedToPartitionSize() {
        if (!demoFile.isFile) return
        val raw = demoFile.readBytes()
        val loaded = Engine.loadFromBytes("demo.img", raw)
        assertNull("fixture is unsigned", loaded.avb)
        val partitionSize = 25165824
        val payload = prepareDtboForPartition(raw, partitionSize)
        assertEquals(partitionSize, payload.size)
        assertArrayEquals(raw, payload.copyOfRange(0, raw.size))
        assertTrue(payload.copyOfRange(raw.size, raw.size + 16).all { it == 0.toByte() })
        assertTrue(payload.copyOfRange(partitionSize - 16, partitionSize).all { it == 0.toByte() })
    }

    @Test
    fun oversizeImageAndNonDtboAreRejected() {
        if (!demoFile.isFile) return
        val raw = demoFile.readBytes()
        val tooSmall = assertThrows(IllegalArgumentException::class.java) { prepareDtboForPartition(raw, raw.size - 1) }
        assertTrue(tooSmall.message!!.contains("超过目标分区"))
        assertThrows(Exception::class.java) { prepareDtboForPartition(ByteArray(4096) { 0x5a }, 25165824) }
    }
}
