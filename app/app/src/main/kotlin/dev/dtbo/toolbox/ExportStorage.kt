package dev.dtbo.toolbox

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import dev.dtbo.core.sha256Hex
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Saves DTBO images to the destination selected in Settings.
 *
 * - Default destination: public Download (MediaStore.Downloads on Android 10+, direct public
 *   directory on Android 8/9 with WRITE_EXTERNAL_STORAGE).
 * - Custom destination: a persisted Storage Access Framework tree chosen by the user.
 *
 * Both paths create a unique name, write the whole file, read it back and verify SHA-256 before
 * reporting success. No existing export is overwritten.
 */
object ExportStorage {
    private const val MIME_TYPE = "application/octet-stream"
    private const val DOWNLOAD_RELATIVE_PATH = "Download/"
    private const val PREFS_NAME = "dtbo_settings"
    private const val KEY_TREE_URI = "export_tree_uri"
    private const val KEY_TREE_LABEL = "export_tree_label"

    data class ExportResult(
        val displayName: String,
        val uri: Uri,
        val size: Int,
        val sha256: String,
        val locationLabel: String,
    ) {
        val displayLocation: String get() = "$locationLabel/$displayName"
    }

    /** A previous export can be deleted or overwritten outside the app. */
    internal fun stillSaved(context: Context, saved: ExportResult, location: ExportLocation): Boolean = try {
        val resolver = context.contentResolver
        val uri = saved.uri
        val sameName = if (uri.scheme == "file") uri.lastPathSegment == saved.displayName
            else queryDisplayName(resolver, uri) == saved.displayName
        sameName && saved.locationLabel == location.displayLabel && isAccessValid(context, location) &&
            resolver.openInputStream(uri)?.use { matchesExport(it, saved.size, saved.sha256) } == true
    } catch (_: Exception) {
        false
    }

    internal fun matchesExport(input: InputStream, size: Int, sha: String): Boolean =
        sha256Hex(input, size) == sha

    fun load(context: Context): ExportLocation {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val treeUri = prefs.getString(KEY_TREE_URI, null)?.takeIf { it.isNotBlank() }
        val label = prefs.getString(KEY_TREE_LABEL, null).orEmpty()
        return if (treeUri == null) ExportLocation() else ExportLocation(treeUri, label)
    }

    /** Persists a user-picked folder and takes the persistable read/write grant. */
    fun selectTree(context: Context, treeUri: Uri): ExportLocation {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (e: SecurityException) {
            throw IOException("无法持久化保存目录授权：${e.message ?: "系统拒绝"}", e)
        }
        val label = describeTree(context, treeUri)
        val location = ExportLocation(treeUri.toString(), label)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_TREE_URI, location.treeUri)
            .putString(KEY_TREE_LABEL, location.label)
            .apply()
        return location
    }

    fun resetToDefault(context: Context): ExportLocation {
        val previous = load(context).treeUri
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_TREE_LABEL)
            .apply()
        if (previous != null) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(previous),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        return ExportLocation()
    }

    fun isAccessValid(context: Context, location: ExportLocation): Boolean {
        if (location.isDefault) return true
        val uri = runCatching { Uri.parse(location.treeUri) }.getOrNull() ?: return false
        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
    }

    fun save(
        context: Context,
        requestedName: String,
        bytes: ByteArray,
        location: ExportLocation = load(context),
        expectedSha256: String? = null,
    ): ExportResult {
        if (bytes.isEmpty()) throw IOException("导出内容为空")
        val payload = Payload(bytes.size, expectedSha256?.lowercase() ?: sha256Hex(bytes)) { it.write(bytes) }
        return savePayload(context, requestedName, location, payload)
    }

    /** Export the verified installer directly from the app cache, independent of the DTBO folder. */
    internal fun saveDownload(context: Context, requestedName: String, file: File, expectedSha256: String): ExportResult {
        val payload = Payload(file.length().toInt(), expectedSha256.lowercase()) { out ->
            file.inputStream().use { it.copyTo(out, 256 * 1024) }
        }
        return savePayload(context, requestedName, ExportLocation(), payload)
    }

    private class Payload(val size: Int, val sha256: String, val writeTo: (OutputStream) -> Unit)

    private fun savePayload(context: Context, requestedName: String, location: ExportLocation, payload: Payload): ExportResult {
        val safeName = ExportNaming.sanitize(requestedName)
        return when {
            !location.isDefault -> saveViaTree(context, location, safeName, payload)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> saveViaMediaStore(context, safeName, payload)
            else -> saveLegacy(context, safeName, payload)
        }
    }

    private fun describeTree(context: Context, treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val queried = runCatching {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            queryDisplayName(context.contentResolver, docUri)
        }.getOrNull()
        val volume = docId.substringBefore(':', "")
        val path = docId.substringAfter(':', "").trim('/')
        val prefix = when {
            volume == "primary" -> "内部存储"
            volume == "home" -> "文档"
            volume.isNotBlank() && !volume.equals("raw", true) -> "存储卡 $volume"
            else -> null
        }
        if (prefix != null) return if (path.isEmpty()) prefix else "$prefix/$path"
        return queried?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: ExportLocation.CUSTOM_FALLBACK
    }

    private fun saveViaTree(context: Context, location: ExportLocation, requestedName: String, payload: Payload): ExportResult {
        val resolver = context.contentResolver
        val treeUri = Uri.parse(location.treeUri)
        if (!isAccessValid(context, location)) {
            throw IOException("保存目录授权已失效，请在设置中重新选择")
        }
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val existing = queryChildNames(resolver, treeUri, treeDocId)
        val candidate = ExportNaming.unique(requestedName, existing)
        val docUri = try {
            DocumentsContract.createDocument(resolver, parentUri, MIME_TYPE, candidate)
        } catch (t: Throwable) {
            throw IOException("保存目录无法创建文件：${t.message ?: t.javaClass.simpleName}", t)
        } ?: throw IOException("保存目录拒绝创建文件")
        try {
            resolver.openOutputStream(docUri, "w")?.use { out ->
                payload.writeTo(out)
                out.flush()
            } ?: throw IOException("无法打开保存目录输出流")
            val actual = resolver.openInputStream(docUri)?.use(::sha256Hex)
                ?: throw IOException("无法回读已保存文件")
            if (actual != payload.sha256) throw IOException("保存文件回读 SHA-256 不一致")
            val actualName = queryDisplayName(resolver, docUri) ?: candidate
            return ExportResult(actualName, docUri, payload.size, actual, location.displayLabel)
        } catch (t: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
            throw if (t is IOException) t else IOException(t.message ?: t.javaClass.simpleName, t)
        }
    }

    private fun queryChildNames(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        treeDocId: String,
    ): Set<String> {
        val names = HashSet<String>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        resolver.query(childrenUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (nameCol >= 0) while (c.moveToNext()) c.getString(nameCol)?.let { names.add(it) }
        }
        return names
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(context: Context, requestedName: String, payload: Payload): ExportResult {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val candidate = ExportNaming.unique(requestedName, existingDownloadNames(resolver))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, candidate)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE)
            put(MediaStore.MediaColumns.RELATIVE_PATH, DOWNLOAD_RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("系统 Downloads 媒体库拒绝创建文件")
        try {
            resolver.openOutputStream(uri, "w")?.use { out -> payload.writeTo(out) }
                ?: throw IOException("无法打开 Downloads 输出流")
            val actual = resolver.openInputStream(uri)?.use(::sha256Hex) ?: throw IOException("无法回读 Downloads 文件")
            if (actual != payload.sha256) throw IOException("Downloads 回读 SHA-256 不一致")
            val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            val updated = resolver.update(uri, publish, null, null)
            if (updated <= 0) throw IOException("无法发布 Downloads 文件")
            val actualName = queryDisplayName(resolver, uri) ?: candidate
            return ExportResult(actualName, uri, payload.size, actual, ExportLocation.DEFAULT_LABEL)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw if (t is IOException) t else IOException(t.message ?: t.javaClass.simpleName, t)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun existingDownloadNames(resolver: android.content.ContentResolver): Set<String> {
        val names = HashSet<String>()
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("Download/%")
        resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { c ->
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val pathCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            while (c.moveToNext()) {
                val path = c.getString(pathCol) ?: continue
                if (path.trimEnd('/') == Environment.DIRECTORY_DOWNLOADS) c.getString(nameCol)?.let { names.add(it) }
            }
        }
        return names
    }

    private fun queryDisplayName(resolver: android.content.ContentResolver, uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun sha256Hex(input: InputStream, expectedSize: Int? = null): String {
        var total = 0L
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (expectedSize != null && total > expectedSize) return ""
            if (read > 0) digest.update(buffer, 0, read)
        }
        if (expectedSize != null && total != expectedSize.toLong()) return ""
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, requestedName: String, payload: Payload): ExportResult {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法打开公共 Download 文件夹")
        val dot = requestedName.lastIndexOf('.')
        val base = if (dot > 0) requestedName.substring(0, dot) else requestedName
        val extension = if (dot > 0) requestedName.substring(dot) else ""
        var target = File(dir, requestedName)
        var index = 1
        // createNewFile is the atomic reservation; exists()+FileOutputStream would leave a
        // check-then-overwrite window for another writer in the public directory.
        while (!target.createNewFile()) {
            target = File(dir, "$base ($index)$extension")
            index++
        }
        try {
            FileOutputStream(target).use { out ->
                payload.writeTo(out)
                out.flush()
                out.fd.sync()
            }
            val actual = target.inputStream().use(::sha256Hex)
            if (actual != payload.sha256) throw IOException("Downloads 回读 SHA-256 不一致")
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(MIME_TYPE), null)
            return ExportResult(target.name, Uri.fromFile(target), payload.size, actual, ExportLocation.DEFAULT_LABEL)
        } catch (t: Throwable) {
            runCatching { target.delete() }
            throw if (t is IOException) t else IOException(t.message ?: t.javaClass.simpleName, t)
        }
    }
}
