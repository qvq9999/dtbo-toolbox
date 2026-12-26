package dev.dtbo.toolbox

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.util.Base64

/**
 * Writes the chosen project number into the cloud feature cache, wipes com.oplus.cosa's data
 * directories and recreates only the modified feature-cache file with original ownership.
 */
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
        val entry = "    <string name=\"ro.boot.prjname\">$code</string>"
        val src = original?.takeIf { it.contains("<map") }
        if (src == null) return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n$entry\n</map>\n"
        val re = Regex("<string name=\"ro\\.boot\\.prjname\">[^<]*</string>")
        if (re.containsMatchIn(src)) return re.replace(src, entry.trim())
        return src.replace("</map>", "$entry\n</map>")
    }

    fun apply(context: Context, code: String): Result {
        if (!CloudCode.isValid(code)) return Result(false, "机型代码需为 5–6 位数字")
        // Operate on the Android user that owns this app instance. Hard-coding user 0 would wipe
        // the wrong package instance in a work profile / secondary user.
        val userId = Process.myUid() / 100_000
        val appInfo = try {
            context.packageManager.getApplicationInfo(PKG, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return Result(false, "设备未安装云控应用 $PKG")
        }
        // Different root managers expose different mount namespaces. Probe the canonical CE/DE
        // paths (including the mirror paths used by newer Android releases) in the SAME root shell
        // that will later wipe the directory, instead of trusting app-side PackageManager paths.
        val ceCandidates = CloudPaths.ceCandidates(appInfo.dataDir, userId)
        val deCandidates = CloudPaths.deCandidates(userId)
        val probeScript = (ceCandidates + deCandidates).joinToString("\n") { p ->
            "if [ -d '$p' ]; then echo 'DIR|$p|'$(/system/bin/stat -c '%u:%g' '$p' 2>&1); " +
                "elif [ -e '$p' ] || [ -L '$p' ]; then echo 'OTHER|$p|'$(/system/bin/stat -c '%F|%u:%g' '$p' 2>&1); " +
                "else echo 'MISS|$p'; fi"
        }
        val probe = Engine.suGlobal(probeScript, 20)
        val lines = probe.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val dirs = lines.filter { it.startsWith("DIR|") }.mapNotNull { line ->
            val parts = line.split('|', limit = 3)
            val path = parts.getOrNull(1) ?: return@mapNotNull null
            val owner = parts.getOrNull(2)?.trim()?.takeIf { Regex("^\\d+:\\d+$").matches(it) }
            path to owner
        }.toMap()
        val dataDir = (ceCandidates + deCandidates).firstOrNull { it in dirs }
            ?: return Result(false, "云控数据目录不可用（root 退出码 ${probe.exit}）：" +
                lines.joinToString("；").take(700) + probe.err.trim().take(180))
        val deDir = deCandidates.firstOrNull { it in dirs } ?: "/data/user_de/$userId/$PKG"
        val pref = "$dataDir/shared_prefs/$PREF_FILE"
        val ownerText = dirs[dataDir] ?: "${appInfo.uid}:${appInfo.uid}"
        val statOk = dirs[dataDir] != null
        val oldXml = Engine.suGlobal("cat '$pref' 2>/dev/null", 30).text
        val xml = buildXml(oldXml, code)
        val stop = Engine.suGlobal("am force-stop --user $userId $PKG", 30)
        if (!stop.ok) {
            return Result(false, "停止云控失败：${(stop.err.ifEmpty { stop.text }).take(160)}")
        }
        val wipeCmd = "for d in '$dataDir' '$deDir'; do if [ -d \"\$d\" ]; then find \"\$d\" -mindepth 1 -maxdepth 1 -exec rm -rf {} + || exit 1; fi; done"
        val wipe = Engine.suGlobal(wipeCmd, 120)
        if (!wipe.ok) return Result(false, "清空失败：${(wipe.err.ifEmpty { wipe.text }).take(120)}")
        val b64 = Base64.encodeToString(xml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val writeCmd = "mkdir -p '$dataDir/shared_prefs' && echo '$b64' | base64 -d > '$pref' && " +
            "chown -R $ownerText '$dataDir' && chmod 771 '$dataDir' '$dataDir/shared_prefs' && chmod 660 '$pref' && " +
            "(chcon -R --reference='$dataDir' '$dataDir' 2>/dev/null || restorecon -RF '$dataDir' 2>/dev/null || true) && sync"
        val write = Engine.suGlobal(writeCmd, 60)
        if (!write.ok) return Result(false, "写入机型失败：${write.text.takeLast(160)}")
        val readBack = Engine.suGlobal("cat '$pref'", 30).text
        // Keep the cloud app stopped after writing the new cache; the user should not have to stop it
        // manually before reopening it.
        val stopAgain = Engine.suGlobal("am force-stop --user $userId $PKG", 30)
        val ok = readBack.contains("<string name=\"ro.boot.prjname\">$code</string>")
        val ownerNote = if (statOk) "" else "；所有权探测失败，已按包 UID ${appInfo.uid} 恢复"
        val stopNote = if (stopAgain.ok) "，已停止云控应用，重新打开后生效"
        else "；停止云控应用失败：${(stopAgain.err.ifEmpty { stopAgain.text }).take(120)}"
        return if (ok) Result(true, "已清空云控数据并写入机型 $code（ro.boot.prjname）$stopNote$ownerNote")
        else Result(false, "回读校验失败：未找到写入的项目号 $code（目录 $dataDir）")
    }
}
