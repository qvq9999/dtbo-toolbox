package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportLocationTest {
    @Test fun cachedExportRequiresCorrectLengthAndContents() {
        val data = byteArrayOf(1, 2, 3)
        val hash = dev.dtbo.core.sha256Hex(data)
        org.junit.Assert.assertTrue(ExportStorage.matchesExport(data.inputStream(), 3, hash))
        for (changed in listOf(data.copyOf(2), data.copyOf(4), byteArrayOf(1, 2, 4))) {
            org.junit.Assert.assertFalse(ExportStorage.matchesExport(changed.inputStream(), 3, hash))
        }
    }

    @Test
    fun sanitizeStripsDirectoriesAndNul() {
        assertEquals("dtbo.img", ExportNaming.sanitize("../../dtbo.img"))
        assertEquals("dtbo.img", ExportNaming.sanitize("C:\\temp\\dtbo.img"))
        assertEquals("dtbo_export.img", ExportNaming.sanitize("  "))
        assertEquals("dtbo.img", ExportNaming.sanitize("dtbo\u0000.img"))
    }

    @Test
    fun uniqueAppendsCounterWithoutOverwriting() {
        assertEquals("dtbo.img", ExportNaming.unique("dtbo.img", emptySet()))
        assertEquals("dtbo (1).img", ExportNaming.unique("dtbo.img", setOf("dtbo.img")))
        assertEquals("dtbo (2).img", ExportNaming.unique("dtbo.img", setOf("dtbo.img", "dtbo (1).img")))
        assertEquals("dtbo (1)", ExportNaming.unique("dtbo", setOf("dtbo")))
    }

    @Test
    fun locationLabelsReflectDefaultOrCustomDestination() {
        assertEquals("Download", ExportLocation().displayLabel)
        assertTrue(ExportLocation().isDefault)
        val custom = ExportLocation("content://tree/primary%3ADTBO", "内部存储/DTBO")
        assertEquals("内部存储/DTBO", custom.displayLabel)
        assertEquals("自定义目录", ExportLocation("content://tree/x", "").displayLabel)
    }
}
