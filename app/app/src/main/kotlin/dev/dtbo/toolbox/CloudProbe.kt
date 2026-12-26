package dev.dtbo.toolbox

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process

/**
 * Reads the real cloud state: the cloud app's cached project code, its running processes and the
 * module heartbeat (written inside com.oplus.cosa after the hooks are installed).
 *
 * Everything here needs root because the data belongs to another app and because KernelSU's
 * per-process mount namespace hides other packages' /data/user/0 entries from a plain `su -c`.
 */
object CloudProbe {
    fun probe(context: Context, rootGranted: Boolean): CloudLiveProbe {
        val appInfo = try {
            context.packageManager.getApplicationInfo(CloudControl.TARGET_PACKAGE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return CloudLiveProbe(rootAvailable = rootGranted, error = "设备未安装云控应用 ${CloudControl.TARGET_PACKAGE}")
        }
        if (!rootGranted) {
            return CloudLiveProbe(rootAvailable = false, error = "未取得 root，无法读取云控缓存与 Hook 状态")
        }
        val userId = Process.myUid() / 100_000
        val candidates = CloudPaths.ceCandidates(appInfo.dataDir, userId) + CloudPaths.deCandidates(userId)
        val result = Engine.suGlobal(CloudProbeScript.build(candidates), 25)
        if (!result.ok) {
            val detail = result.err.trim().ifEmpty { result.text.trim() }.take(160)
            return CloudLiveProbe(rootAvailable = true, error = "读取云控状态失败${if (detail.isEmpty()) "" else "：$detail"}")
        }
        return CloudProbeScript.parse(result.text)
    }
}
