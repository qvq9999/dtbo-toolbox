package dev.dtbo.toolbox

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import java.io.File
import java.io.StringReader
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** Stop COSA, clear its data for the current Android user, then restore only the edited XML. */
object CloudReset {
    data class Result(val ok: Boolean, val message: String)

    private const val PKG = CloudControl.TARGET_PACKAGE
    private const val PREF_FILE = CloudControl.CACHE_PREF_FILE

    /** Project code currently stored in the cloud feature cache, or null when absent. */
    fun readCode(xml: String?): String? {
        if (xml.isNullOrBlank()) return null
        val m = Regex("<string name=\"ro\\.boot\\.prjname\">([^<]*)</string>").find(xml) ?: return null
        return m.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }

    fun buildXml(original: String?, code: String): String {
        require(CloudCode.isValid(code))
        val src = original ?: "<map/>"
        require(!src.contains("<!DOCTYPE", ignoreCase = true) && !src.contains("<!ENTITY", ignoreCase = true))
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(src)))
        val root = doc.documentElement
        require(root.tagName == "map")
        val name = "ro.boot.prjname"
        val entries = (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
            .filter { it.getAttribute("name") == name }
        require(entries.size <= 1 && entries.all { it.tagName == "string" })
        val entry = entries.firstOrNull() ?: doc.createElement("string").also {
            it.setAttribute("name", name)
            root.appendChild(it)
        }
        entry.textContent = code.trim()
        val output = StringWriter()
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(doc), StreamResult(output))
        return output.toString()
    }

    fun apply(context: Context, code: String): Result {
        if (!CloudCode.isValid(code)) return Result(false, "机型代码需为 5–6 位数字")
        val userId = Process.myUid() / 100_000
        val appInfo = try {
            context.packageManager.getApplicationInfo(PKG, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return Result(false, "设备未安装云控应用 $PKG")
        }
        return reset(userId, appInfo.uid, code.trim(), context.cacheDir, Engine::suGlobal)
    }

    internal fun reset(
        userId: Int, uid: Int, code: String, cacheDir: File, shell: (String, Long) -> ShellResult,
    ): Result {
        require(userId >= 0 && uid >= 0 && uid / 100_000 == userId)
        require(CloudCode.isValid(code))
        val stop = shell("am force-stop --user $userId $PKG", 30)
        if (!stop.ok) return Result(false, "停止云控失败，未清空数据")

        // Keep the source preference in memory. No file is created before pm clear succeeds.
        val candidates = CloudPaths.ceCandidates(null, userId) + CloudPaths.deCandidates(userId)
        fun owned(path: String) = "[ -d '$path' ] && [ ! -L '$path' ] && [ \"\$(stat -c %u '$path')\" = '$uid' ]"
        val probe = shell(candidates.joinToString("\n") { path ->
            "if ${owned(path)}; then echo '$path'; fi"
        }, 20)
        val dirs = probe.text.lines().filter { it in candidates }
        if (!probe.ok || dirs.isEmpty()) return Result(false, "无法确认当前用户的云控目录和所有者")
        val paths = dirs.map { "$it/shared_prefs/$PREF_FILE" }
        val existing = shell(paths.joinToString("\n") { p ->
            "if [ -e '$p' ] || [ -L '$p' ] || [ -e '$p.bak' ]; then echo '$p'; fi"
        }, 15)
        if (!existing.ok) return Result(false, "无法检查原缓存，未清空数据")
        val pref = existing.text.lines().firstOrNull { it in paths } ?: paths.first()
        val dir = pref.substringBeforeLast('/')
        val dataDir = dir.substringBeforeLast('/')
        val safe = "${owned(dataDir)} && [ ! -L '$dir' ] && [ ! -L '$pref' ] && [ ! -e '$pref.bak' ] && [ ! -L '$pref.bak' ]"
        val read = shell(
            "$safe || exit 1; if [ -e '$pref' ]; then [ -f '$pref' ] && cat '$pref'; else exit 42; fi", 30,
        )
        val original = when (read.exit) {
            0 -> read.text
            42 -> null
            else -> return Result(false, "原缓存不可读或存在待恢复备份，未清空数据")
        }
        val xml = runCatching { buildXml(original, code) }.getOrNull()
            ?: return Result(false, "原缓存格式异常，未清空数据")

        val clear = shell("pm clear --user $userId $PKG", 120)
        if (!clear.ok || clear.text.lineSequence().none { it.trim() == "Success" }) {
            return Result(false, "未确认云控数据已清空，未写入新配置")
        }
        val staged = try {
            File.createTempFile("cloud_pref_", ".xml", cacheDir)
        } catch (_: java.io.IOException) {
            return Result(false, "云控数据已清空，创建临时配置失败，请重试")
        }
        try {
            staged.writeText(xml)
            // Android can recreate the app directory during clear. Recheck ownership and do
            // not overwrite a preference recreated by a process that started in the meantime.
            val empty = "$safe && [ ! -e '$pref' ]"
            val write = shell(
                "$empty || exit 1; " +
                    "if [ ! -d '$dir' ]; then mkdir '$dir' && chown $uid:$uid '$dir' && chmod 771 '$dir' || exit 1; fi; " +
                    "restorecon '$dir' || exit 1; " +
                    "tmp=\$(mktemp '$dir/.dtbo.XXXXXX') || exit 1; trap 'rm -f \"\$tmp\"' EXIT; " +
                    "cat '${staged.absolutePath}' > \"\$tmp\" && chown $uid:$uid \"\$tmp\" && chmod 660 \"\$tmp\" && " +
                    "restorecon \"\$tmp\" && $empty && mv -f \"\$tmp\" '$pref'", 30,
            )
            if (!write.ok) return Result(false, "云控数据已清空，写入新配置失败，请重试")
            val back = shell("$safe && cat '$pref'", 15)
            return if (back.ok && back.text == xml && readCode(back.text) == code)
                Result(true, "已停止云控、清空数据并写入机型 $code，重新打开云控应用后生效")
            else Result(false, "云控数据已清空，新配置回读校验失败，请刷新查看实际状态")
        } catch (_: java.io.IOException) {
            return Result(false, "云控数据已清空，写入新配置失败，请重试")
        } finally {
            staged.delete()
        }
    }
}
