package dev.dtbo.toolbox

import dev.dtbo.core.DtboImage
import dev.dtbo.core.FdtException
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.DtboEntry
import dev.dtbo.core.FdtNode
import dev.dtbo.core.FdtProperty
import dev.dtbo.core.u32Bytes
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class FlashSafetyTest {
    @Test fun unknownProjectWithoutHardwareOrPanelMetadataIsAllowed() {
        val raw = unsigned()
        assertEquals(1, validateFlashDtbo(raw))
        assertSame(raw, prepareDtboForPartition(raw, raw.size))
    }

    @Test fun corruptTreeIsRejectedEvenWithValidTableAndFdtHeader() {
        val raw = unsigned()
        val entry = DtboImage.parse(raw).entries.single()
        val tree = FdtBlob.parseHeader(entry.dtBytes)
        ByteBuffer.wrap(raw).putInt(entry.dtOffset + tree.offStruct, 0x12345678)
        assertThrows(FdtException::class.java) { validateFlashDtbo(raw) }
        assertThrows(FdtException::class.java) { prepareDtboForPartition(raw, raw.size) }
    }

    private fun unsigned(): ByteArray {
        val node = FdtNode("")
        node.props.add(FdtProperty("oplus,project-id", u32Bytes(10)))
        val dt = FdtBlob(node, ByteArray(16)).serialize()
        val entry = DtboEntry(0, dt.size, 0, 0, 0, ByteArray(16), dt)
        return DtboImage(32, 32, 4096, 0, mutableListOf(entry), ByteArray(0)).serialize()
    }

    @Test fun resigningStillRequiresFullCoverageAndSignedDtboDescriptor() {
        val raw = unsigned()
        val size = raw.size.toLong()
        val image = raw.copyOf(raw.size + 4096)
        val footer = image.size - 64
        ByteBuffer.wrap(image).apply {
            position(footer)
            put(DtboImage.AVB_MAGIC)
            putLong(footer + 12, size)
            putLong(footer + 20, size)
            putLong(footer + 28, 1024L)
        }
        val info = AvbSigner.AvbInfo(image.size.toLong(), size, "dtbo", "sha256", "", "SHA256_RSA4096", 0, "", emptyList(), size)
        checkDtboSignatureMetadata(image, info)
        for (bad in listOf(info.copy(algorithm = "NONE"), info.copy(partitionName = "boot"),
            info.copy(hashImageSize = size - 1), info.copy(partitionSize = size))) {
            assertThrows(IllegalArgumentException::class.java) { checkDtboSignatureMetadata(image, bad) }
        }
        ByteBuffer.wrap(image).putLong(footer + 28, Long.MAX_VALUE)
        assertThrows(IllegalArgumentException::class.java) { checkDtboSignatureMetadata(image, info) }
    }

    @Test fun rebootMarkerSurvivesTaskRemovalAndExpiresOnNextBoot() {
        assertEquals(PendingReboot("b", "backup.img"), pendingReboot("b", 7, 7, "backup.img"))
        assertEquals(PendingReboot("b", null), pendingReboot("b", 7, -1, null))
        assertNull(pendingReboot("b", 7, 8, null))
        assertNull(pendingReboot(null, 7, 7, null))
    }
}
