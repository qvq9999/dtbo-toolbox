package dev.dtbo.toolbox

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CacheManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    @Test
    fun clearRemovesPreviousCachesButKeepsActiveSessionAndUserFiles() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        write(File(cache, "unpack/dtb.0"), "unpacked")
        write(File(cache, "repack/dtbo.img"), "repacked")
        write(File(cache, "avb_tmp/tmpfile"), "tmp")
        write(File(cache, "avb_sign_1/dtbo_signed.img"), "sign")
        write(File(cache, "avb_verify_2/dtbo.img"), "verify")
        write(File(cache, "avb_inspect_3.img"), "inspect")
        write(File(cache, "flash_signed_a_4.img"), "flash")
        val current = File(cache, "session/current.img")
        write(current, "current-session")
        write(File(cache, "session/old.img"), "old-session")
        write(File(files, "bin/avbtool"), "tool")
        write(File(files, "session/legacy.img"), "legacy")
        write(File(files, "backups/old.img"), "backup")
        write(File(files, "keep.txt"), "user-data")

        val before = CacheManager.snapshot(cache, files)
        val result = CacheManager.clear(cache, files, current)

        assertTrue(result.freedBytes > 0)
        assertTrue(result.removedEntries > 0)
        assertEquals("current-session", current.readText())
        assertFalse(File(cache, "unpack").exists())
        assertFalse(File(cache, "repack").exists())
        assertFalse(File(cache, "avb_tmp").exists())
        assertFalse(File(cache, "avb_sign_1").exists())
        assertFalse(File(cache, "avb_verify_2").exists())
        assertFalse(File(cache, "avb_inspect_3.img").exists())
        assertFalse(File(cache, "flash_signed_a_4.img").exists())
        assertFalse(File(cache, "session/old.img").exists())
        assertFalse(File(files, "bin").exists())
        assertFalse(File(files, "session").exists())
        assertEquals("backup", File(files, "backups/old.img").readText())
        assertEquals("user-data", File(files, "keep.txt").readText())
        val after = CacheManager.snapshot(cache, files)
        assertEquals(1, after.files)
        assertEquals("current-session".length.toLong(), after.bytes)
        assertEquals(before.bytes - after.bytes, result.freedBytes)
        assertEquals(after.bytes, result.remainingBytes)
        assertEquals(after, result.remaining)
    }

    @Test
    fun clearWithoutPreserveRemovesAllManagedCaches() {
        val cache = temp.newFolder("cache2")
        val files = temp.newFolder("files2")
        write(File(cache, "session/a.img"), "a")
        write(File(files, "last_signed_dtbo.img"), "signed")
        write(File(files, "backups/slot_b/old.img"), "only-copy")
        val result = CacheManager.clear(cache, files, null)
        assertEquals("only-copy", File(files, "backups/slot_b/old.img").readText())
        assertEquals(0, CacheManager.snapshot(cache, files).files)
        assertTrue(result.freedBytes > 0)
        assertFalse(File(cache, "session").exists())
        assertFalse(File(files, "last_signed_dtbo.img").exists())
    }

    @Test
    fun taskRemovalDoesNotInterruptStagedFiles() {
        val cache = temp.newFolder("task")
        write(File(cache, "session/current.img"), "session")
        val staged = File(cache, "flash_signed_a_1.img")
        write(staged, "payload")
        CacheManager.clearSessions(cache)
        assertFalse(File(cache, "session").exists())
        assertEquals("payload", staged.readText())
    }

    @Test
    fun formatBytesUsesReadableUnits() {
        assertEquals("0 B", CacheManager.formatBytes(0))
        assertEquals("1.0 KB", CacheManager.formatBytes(1024))
        assertEquals("1.5 MB", CacheManager.formatBytes(1024L * 1024 + 512 * 1024))
    }
}
