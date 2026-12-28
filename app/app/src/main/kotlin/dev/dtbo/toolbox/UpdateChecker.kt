package dev.dtbo.toolbox

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import dev.dtbo.core.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

internal fun shouldSuppressUpdate(tag: String, ignoredTag: String?, manual: Boolean): Boolean =
    !manual && tag == ignoredTag

/**
 * Read-only updater against public Gitee/GitHub Releases. No credentials, telemetry or automatic
 * installation: checks the latest release, validates version ordering, checksum and APK signing
 * certificate before the UI offers an install.
 */
object UpdateChecker {
    private const val MAX_APK_BYTES = 200L * 1024 * 1024

    data class ReleaseInfo(
        val tag: String,
        val versionName: String,
        val versionCode: Int?,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        val releaseUrl: String,
        val sizeBytes: Long,
        val sha256: String?,
        val source: String,
    )

    private data class Source(val label: String, val api: String, val releasesUrl: String, val origin: String)

    private val SOURCES = listOf(
        Source(
            "Gitee",
            "https://gitee.com/api/v5/repos/qvq9999/dtbo-toolbox/releases/latest",
            "https://gitee.com/qvq9999/dtbo-toolbox/releases",
            "https://gitee.com",
        ),
        Source(
            "GitHub",
            "https://api.github.com/repos/qvq9999/dtbo-toolbox/releases/latest",
            "https://github.com/qvq9999/dtbo-toolbox/releases",
            "https://github.com",
        ),
    )

    /** Returns null when the latest published release is not newer than the installed version. */
    suspend fun latest(currentVersion: String, currentCode: Int): ReleaseInfo? = withContext(Dispatchers.IO) {
        val failures = ArrayList<String>()
        for (src in SOURCES) {
            try {
                val json = getText(src.api, 2 * 1024 * 1024).let { JSONObject(it) }
                return@withContext parseRelease(json, src, currentVersion, currentCode)
            } catch (e: Exception) {
                failures.add("${src.label}: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        throw IOException("未获取到更新信息（${failures.joinToString("；")}）")
    }

    private fun parseRelease(json: JSONObject, src: Source, currentVersion: String, currentCode: Int): ReleaseInfo? {
        val tag = json.optString("tag_name").trim().ifBlank { json.optString("name").trim() }
        val version = tag.removePrefix("v").removePrefix("V")
        require(Regex("^\\d+\\.\\d+\\.\\d+$").matches(version)) { "发布版本号格式无效：$tag" }
        if (!newer(version, currentVersion)) return null
        val notes = json.optString("body").orEmpty()
        val codeMatch = Regex("versionCode\\s*[:=]?\\s*(\\d+)", RegexOption.IGNORE_CASE).find(notes)
        val code = codeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (code != null && code <= currentCode) return null

        val assets = json.optJSONArray("assets")
        var apkName = ""
        var apkUrl = ""
        var apkSize = 0L
        var checksumUrl = ""
        if (assets != null) for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name").orEmpty()
            val url = assetUrl(a, src.origin)
            if (name.equals("checksums.txt", true) || name.equals("sha256.txt", true)) checksumUrl = url
            if (!name.endsWith(".apk", true) || url.isEmpty()) continue
            val preferred = name.contains("DTBOToolbox", true) && name.contains("release", true)
            if (apkUrl.isEmpty() || (preferred && !apkName.contains("release", true))) {
                apkName = name; apkUrl = url; apkSize = a.optLong("size", 0L)
            }
        }
        require(apkUrl.startsWith("https://")) { "${src.label} 发布未找到 HTTPS APK 资产" }
        val sha = if (checksumUrl.startsWith("https://")) readChecksum(checksumUrl, apkName) else null
        val releaseUrl = json.optString("html_url").takeIf { it.startsWith("https://") } ?: src.releasesUrl
        return ReleaseInfo(tag, version, code, notes, apkName, apkUrl, releaseUrl, apkSize, sha, src.label)
    }

    private fun assetUrl(asset: JSONObject, origin: String): String {
        val raw = asset.optString("browser_download_url").ifBlank { asset.optString("download_url") }.trim()
        if (raw.isEmpty()) return ""
        val url = if (raw.startsWith("/")) origin + raw else raw
        return url.takeIf { it.startsWith("https://") }.orEmpty()
    }

    private fun readChecksum(url: String, apkName: String): String? {
        val text = runCatching { getText(url, 256 * 1024) }.getOrNull() ?: return null
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        for (line in lines) {
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 2) continue
            val hash = parts[0].removePrefix("sha256:").lowercase(Locale.US)
            if (!Regex("^[0-9a-f]{64}$").matches(hash)) continue
            val file = parts[1].trimStart('*', '.', '/').substringAfterLast('/')
            if (file.equals(apkName, true)) return hash
        }
        return null
    }

    private fun newer(candidate: String, current: String): Boolean {
        val a = candidate.split('.').mapNotNull { it.toIntOrNull() }
        val b = current.split('.').mapNotNull { it.toIntOrNull() }
        if (a.size != 3 || b.size != 3) return false
        for (i in 0 until 3) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "非 HTTPS 更新地址被拒绝" }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 10000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Accept", "application/json, text/plain, */*")
        conn.setRequestProperty("User-Agent", "DTBOToolbox/0.2.0")
        return conn
    }

    private fun getText(url: String, maxBytes: Int): String {
        val conn = open(url)
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytesLimited(maxBytes).toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    private fun InputStream.readBytesLimited(maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            if (out.size() + n > maxBytes) throw IOException("更新响应超过大小限制")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Keep one verified APK in the FileProvider cache and export a verified copy to Download. */
    suspend fun download(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val target = File(dir, "DTBOToolbox-${release.versionName}-release.apk")
        val tmp = File.createTempFile("download-", ".apk", dir)
        try {
            val digest = downloadToFile(release, tmp, onProgress)
            verifyApk(context, tmp, release.versionCode)
            ensureActive()
            if (target.exists() && !target.delete()) throw IOException("无法替换安装缓存")
            if (!tmp.renameTo(target)) throw IOException("无法保存安装缓存")
            try {
                val apkName = release.apkName.ifBlank { target.name }
                ExportStorage.saveDownload(context, apkName, target, digest)
            } catch (t: Throwable) {
                target.delete()
                throw t
            }
            onProgress(100)
            target
        } finally {
            tmp.delete()
        }
    }

    private suspend fun downloadToFile(release: ReleaseInfo, tmp: File, onProgress: (Int) -> Unit): String {
        val conn = open(release.apkUrl)
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            return conn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    streamApk(input, out, total, release.sha256, onProgress)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    internal suspend fun streamApk(
        input: InputStream,
        output: OutputStream,
        total: Long,
        expectedSha256: String?,
        onProgress: (Int) -> Unit,
    ): String {
        if (total > MAX_APK_BYTES) throw IOException("更新包超过 200MB 上限")
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var received = 0L
        var progress = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            received += count
            if (received > MAX_APK_BYTES) throw IOException("更新包超过 200MB 上限")
            output.write(buffer, 0, count)
            digest.update(buffer, 0, count)
            if (total > 0) {
                val percent = (received * 100 / total).coerceAtMost(99).toInt()
                if (percent > progress) {
                    progress = percent
                    onProgress(percent)
                }
            }
        }
        if (received < 1024) throw IOException("更新包内容无效")
        if (total >= 0 && received != total) throw IOException("更新包长度不一致")
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (expectedSha256 != null && !actual.equals(expectedSha256, true)) {
            throw IOException("更新包 SHA-256 校验失败")
        }
        return actual
    }

    private fun verifyApk(context: Context, apk: File, expectedCode: Int?) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else @Suppress("DEPRECATION") {
            PackageManager.GET_SIGNATURES
        }
        val pm = context.packageManager
        val current = pm.getPackageInfo(context.packageName, flags)
        val candidate = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IOException("下载文件不是有效 APK")
        if (candidate.packageName != context.packageName) throw IOException("APK 包名与当前应用不一致")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) candidate.longVersionCode.toInt() else @Suppress("DEPRECATION") candidate.versionCode
        val curCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) current.longVersionCode.toInt() else @Suppress("DEPRECATION") current.versionCode
        if (code <= curCode || (expectedCode != null && code != expectedCode)) {
            throw IOException("APK 版本号不符合升级要求")
        }
        if (!certHash(candidate).equals(certHash(current), true)) {
            throw IOException("APK 签名证书与当前应用不一致")
        }
    }

    private fun certHash(info: PackageInfo): String {
        val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo ?: throw IOException("无法读取 APK 签名信息")
            (si.signingCertificateHistory ?: si.apkContentsSigners).firstOrNull()?.toByteArray()
        } else @Suppress("DEPRECATION") {
            info.signatures?.firstOrNull()?.toByteArray()
        }
        return bytes?.let { sha256Hex(it) } ?: throw IOException("无法读取 APK 签名证书")
    }
}
