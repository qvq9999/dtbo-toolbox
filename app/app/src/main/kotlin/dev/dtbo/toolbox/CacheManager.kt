package dev.dtbo.toolbox

import java.io.File
import java.util.Locale

/**
 * Owns the temporary artifacts created while reading, rebuilding and signing DTBO images.
 * Only app-managed caches are touched; user exports and preferences are never deleted.
 */
object CacheManager {
    data class Snapshot(val bytes: Long, val files: Int)
    data class ClearResult(val freedBytes: Long, val removedEntries: Int, val remaining: Snapshot) {
        val remainingBytes: Long get() = remaining.bytes
    }

    private val CACHE_DIRS = listOf("session", "avb_tmp", "unpack", "repack", "tmp")
    private val CACHE_PREFIXES = listOf("avb_sign_", "avb_verify_", "avb_inspect_", "flash_signed_")
    private val FILES_DIRS = listOf("session", "unpack", "repack", "tmp", "bin")
    private val FILES_ENTRIES = listOf("last_signed_dtbo.img")

    private fun managedEntries(cacheDir: File, filesDir: File): List<File> {
        val entries = ArrayList<File>()
        for (name in CACHE_DIRS) entries.add(File(cacheDir, name))
        cacheDir.listFiles()?.filter { f -> CACHE_PREFIXES.any { f.name.startsWith(it) } }?.let { entries.addAll(it) }
        for (name in FILES_DIRS) entries.add(File(filesDir, name))
        for (name in FILES_ENTRIES) entries.add(File(filesDir, name))
        return entries.filter { it.exists() }.distinctBy { it.absolutePath }
    }

    private fun countTree(file: File): Pair<Long, Int> {
        if (!file.exists()) return 0L to 0
        if (file.isFile) return file.length() to 1
        var bytes = 0L
        var files = 0
        file.walkTopDown().forEach { f ->
            if (f.isFile) {
                bytes += f.length()
                files++
            }
        }
        return bytes to files
    }

    /** Activity teardown must not remove a staging file still used by an IO worker. */
    internal fun clearSessions(cacheDir: File) {
        File(cacheDir, "session").deleteRecursively()
    }

    fun snapshot(cacheDir: File, filesDir: File): Snapshot {
        var bytes = 0L
        var files = 0
        for (entry in managedEntries(cacheDir, filesDir)) {
            val (b, f) = countTree(entry)
            bytes += b
            files += f
        }
        return Snapshot(bytes, files)
    }

    /**
     * Deletes prior unpack/repack/session caches. When [preserveSession] points at the active
     * in-memory session image, that single file is kept so an in-process Activity recreation can
     * still restore the current task.
     */
    fun clear(cacheDir: File, filesDir: File, preserveSession: File? = null): ClearResult {
        val before = snapshot(cacheDir, filesDir).bytes
        val keep = preserveSession?.takeIf { it.isFile }?.canonicalFile
        var removed = 0
        for (entry in managedEntries(cacheDir, filesDir)) {
            if (!entry.exists()) continue
            if (entry.isDirectory) {
                if (keep != null && keep.parentFile?.canonicalFile == entry.canonicalFile) {
                    for (child in entry.listFiles().orEmpty()) {
                        if (child.canonicalFile == keep) continue
                        if (child.deleteRecursively()) removed++
                    }
                } else if (entry.deleteRecursively()) {
                    removed++
                }
            } else if (entry.delete()) {
                removed++
            }
        }
        val after = snapshot(cacheDir, filesDir)
        return ClearResult((before - after.bytes).coerceAtLeast(0), removed, after)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
