package dev.dtbo.toolbox

import java.util.Base64

/** Shared names for the cloud-control feature (UI process, LSPosed module and root probe). */
object CloudControl {
    const val TARGET_PACKAGE = "com.oplus.cosa"
    const val PREFS_GROUP = "cosa_spoofer"
    const val KEY_PRJ = "fake_prjname"
    const val CACHE_PREF_FILE = "prop_and_oplus_feature_sp.xml"
    const val HEARTBEAT_FILE = "dtbo_cloud_status.txt"
    const val HEARTBEAT_VERSION = 1
}

data class CloudModelInfo(val code: String, val name: String, val note: String)

/** Project-number presets shown on the cloud page. */
object CloudModels {
    val presets = listOf(
        CloudModelInfo("24831", "一加 15", "国行"),
        CloudModelInfo("24821", "一加 13T", "国行"),
        CloudModelInfo("24851", "一加 Ace 6", "性能"),
        CloudModelInfo("24875", "一加 13s", "海外"),
    )

    fun preset(code: String?): CloudModelInfo? = presets.firstOrNull { it.code == code?.trim() }

    /** "一加 15 · 24831" for known presets, the raw code otherwise, "—" when unknown. */
    fun label(code: String?): String {
        val c = code?.trim().orEmpty()
        if (c.isEmpty()) return "—"
        val p = preset(c) ?: return c
        return "${p.name} · ${p.code}"
    }
}

/** One process the LSPosed framework reports as currently hooked by this module (API 102+). */
data class CloudTargetInfo(
    val pid: Int,
    val uid: Int,
    val processName: String,
    val state: String,
    val loadedVersionCode: Long,
)

/**
 * What the LSPosed service (libxposed API 101/102) reports for this module. The service binder is
 * delivered by the framework only while the module is enabled, so a non-null value is direct
 * evidence that LSPosed is connected to the module app.
 *
 * runningTargets is null on API 101 frameworks (or when the call failed), and a (possibly empty)
 * list on API 102+ where the framework reports the processes it has actually hooked.
 */
data class LsposedServiceInfo(
    val apiVersion: Int,
    val frameworkName: String,
    val frameworkVersion: String,
    val frameworkVersionCode: Long,
    val properties: Long,
    val scope: List<String>,
    val runningTargets: List<CloudTargetInfo>? = null,
) {
    val hasCloudScope: Boolean get() = CloudControl.TARGET_PACKAGE in scope
    val cloudTargets: List<CloudTargetInfo>
        get() = runningTargets.orEmpty().filter {
            it.processName == CloudControl.TARGET_PACKAGE || it.processName.startsWith(CloudControl.TARGET_PACKAGE + ":")
        }
}

/**
 * Heartbeat written by the module inside the com.oplus.cosa process after it installs the
 * SystemProperties hooks: direct evidence that the hook loaded in the target process, plus the
 * fake project code it is actually returning. (API 102 also reports hooked processes through the
 * framework service; this heartbeat still supplies the returned value and the hook count.)
 */
data class CloudHeartbeat(
    val bootId: String,
    val pid: Int,
    val timeMs: Long,
    val hookCount: Int,
    val fakePrjname: String,
    val frameworkName: String,
    val frameworkVersion: String,
    val apiVersion: Int,
    val processName: String,
    val error: String? = null,
) {
    fun encode(): String = buildString {
        append("v=").append(CloudControl.HEARTBEAT_VERSION).append('\n')
        append("boot=").append(oneLine(bootId)).append('\n')
        append("pid=").append(pid).append('\n')
        append("time=").append(timeMs).append('\n')
        append("hooks=").append(hookCount).append('\n')
        append("fake=").append(oneLine(fakePrjname)).append('\n')
        append("fw=").append(oneLine(frameworkName)).append('\n')
        append("fwver=").append(oneLine(frameworkVersion)).append('\n')
        append("api=").append(apiVersion).append('\n')
        append("proc=").append(oneLine(processName)).append('\n')
        if (!error.isNullOrBlank()) append("err=").append(oneLine(error)).append('\n')
    }

    companion object {
        fun oneLine(value: String, limit: Int = 300): String =
            value.replace('\n', ' ').replace('\r', ' ').trim().take(limit)

        fun parse(text: String?): CloudHeartbeat? {
            if (text.isNullOrBlank()) return null
            val values = HashMap<String, String>()
            for (line in text.lineSequence()) {
                val i = line.indexOf('=')
                if (i <= 0) continue
                values[line.substring(0, i).trim()] = line.substring(i + 1).trim()
            }
            if (values["v"]?.toIntOrNull() != CloudControl.HEARTBEAT_VERSION) return null
            val pid = values["pid"]?.toIntOrNull() ?: return null
            if (pid <= 0) return null
            return CloudHeartbeat(
                bootId = values["boot"].orEmpty(),
                pid = pid,
                timeMs = values["time"]?.toLongOrNull() ?: 0L,
                hookCount = values["hooks"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                fakePrjname = values["fake"].orEmpty(),
                frameworkName = values["fw"].orEmpty(),
                frameworkVersion = values["fwver"].orEmpty(),
                apiVersion = values["api"]?.toIntOrNull() ?: 0,
                processName = values["proc"].orEmpty(),
                error = values["err"]?.takeIf { it.isNotBlank() },
            )
        }
    }
}

data class CloudProcess(val pid: Int, val name: String)

/** Snapshot read from the device (root shell) plus the module heartbeat. */
data class CloudLiveProbe(
    val rootAvailable: Boolean,
    val bootId: String = "",
    val lspdInstalled: Boolean = false,
    val processes: List<CloudProcess> = emptyList(),
    val cacheCode: String? = null,
    val cacheFound: Boolean = false,
    val heartbeat: CloudHeartbeat? = null,
    val heartbeatFound: Boolean = false,
    val error: String? = null,
)

enum class CloudHookStatus { UNKNOWN, NOT_LOADED, ACTIVE, NOT_RUNNING, FAILED }

/**
 * Whether the hook is active right now. A heartbeat only counts when it belongs to the current
 * boot; a heartbeat from an older boot or a dead process is never reported as active.
 */
val CloudLiveProbe.hookStatus: CloudHookStatus
    get() {
        val hb = heartbeat
        if (hb == null) return if (error != null) CloudHookStatus.UNKNOWN else CloudHookStatus.NOT_LOADED
        if (bootId.isNotEmpty() && hb.bootId.isNotEmpty() && bootId != hb.bootId) return CloudHookStatus.NOT_LOADED
        if (hb.hookCount <= 0 || hb.error != null) return CloudHookStatus.FAILED
        return if (processes.any { it.pid == hb.pid }) CloudHookStatus.ACTIVE else CloudHookStatus.NOT_RUNNING
    }

/** Fake project code the module currently returns (or last returned this boot). */
val CloudLiveProbe.lastHookCode: String?
    get() {
        if (hookStatus != CloudHookStatus.ACTIVE && hookStatus != CloudHookStatus.NOT_RUNNING) return null
        return heartbeat?.fakePrjname?.trim()?.takeIf { it.isNotEmpty() }
    }

/** Fake project code actually in effect right now (active hook only). */
val CloudLiveProbe.activeHookCode: String?
    get() = if (hookStatus == CloudHookStatus.ACTIVE) lastHookCode else null

data class CloudSummary(val code: String?, val detail: String)

/**
 * Human-readable headline for the cloud page; never claims an inactive hook is in effect.
 * [frameworkTargets] is the API 102 running-target list for com.oplus.cosa (null = unavailable).
 */
fun summarizeCloud(probe: CloudLiveProbe?, frameworkTargets: List<CloudTargetInfo>? = null): CloudSummary {
    if (probe == null) return CloudSummary(null, "正在检测云控状态…")
    val cache = probe.cacheCode?.trim()?.takeIf { it.isNotEmpty() }
    val hook = probe.activeHookCode
    val frameworkActive = frameworkTargets?.isNotEmpty() == true
    return when {
        cache != null && hook != null && cache == hook -> CloudSummary(cache, "云控缓存与 LSPosed Hook 返回值一致")
        cache != null && hook != null -> CloudSummary(cache, "不一致：缓存 ${CloudModels.label(cache)} / Hook ${CloudModels.label(hook)}")
        cache != null && frameworkActive -> CloudSummary(cache, "云控缓存已读取 · LSPosed 确认 Hook 进程已加载")
        cache != null -> CloudSummary(cache, "仅读到云控缓存，Hook 尚未确认生效")
        hook != null -> CloudSummary(hook, "仅 Hook 生效，云控缓存尚未写入")
        frameworkActive -> CloudSummary(null, "LSPosed 确认 Hook 进程已加载 · 云控缓存尚未写入")
        probe.hookStatus == CloudHookStatus.NOT_RUNNING && probe.lastHookCode != null ->
            CloudSummary(null, "云控进程未运行，本次开机上次 Hook 值 ${probe.lastHookCode}")
        probe.error != null -> CloudSummary(null, probe.error)
        else -> CloudSummary(null, "未检测到云控代码")
    }
}

/** Candidate com.oplus.cosa data directories, in the same order CloudReset probes them. */
object CloudPaths {
    fun ceCandidates(appDataDir: String?, userId: Int): LinkedHashSet<String> = LinkedHashSet<String>().apply {
        appDataDir?.takeIf { it.isNotBlank() }?.let { add(it) }
        add("/data/user/$userId/${CloudControl.TARGET_PACKAGE}")
        if (userId == 0) add("/data/data/${CloudControl.TARGET_PACKAGE}")
        add("/data_mirror/data_ce/default/$userId/${CloudControl.TARGET_PACKAGE}")
    }

    fun deCandidates(userId: Int): List<String> = listOf(
        "/data/user_de/$userId/${CloudControl.TARGET_PACKAGE}",
        "/data_mirror/data_de/default/$userId/${CloudControl.TARGET_PACKAGE}",
    )
}

/** Builds and parses the single root probe used to read the cloud cache and the hook heartbeat. */
object CloudProbeScript {
    fun build(candidates: Collection<String>): String {
        val paths = candidates.joinToString(" ") { "'${it.replace("'", "'\\''")}'" }
        return """
            BOOT=${'$'}(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
            echo "BOOT=${'$'}BOOT"
            if [ -d /data/adb/lspd ]; then echo "LSPD=1"; else echo "LSPD=0"; fi
            echo PIDS_BEGIN
            for d in /proc/[0-9]*; do
              c=${'$'}(tr '\0' ' ' < "${'$'}d/cmdline" 2>/dev/null)
              case "${'$'}c" in com.oplus.cosa*) echo "P=${'$'}{d#/proc/}|${'$'}c";; esac
            done
            echo PIDS_END
            CACHE=""
            HB=""
            for p in $paths; do
              if [ -z "${'$'}CACHE" ] && [ -f "${'$'}p/shared_prefs/prop_and_oplus_feature_sp.xml" ]; then CACHE="${'$'}p/shared_prefs/prop_and_oplus_feature_sp.xml"; fi
              if [ -z "${'$'}HB" ] && [ -f "${'$'}p/files/dtbo_cloud_status.txt" ]; then HB="${'$'}p/files/dtbo_cloud_status.txt"; fi
            done
            echo "CACHE_PATH=${'$'}CACHE"
            echo "HB_PATH=${'$'}HB"
            echo CACHE_BEGIN
            if [ -n "${'$'}CACHE" ]; then base64 "${'$'}CACHE" 2>/dev/null; fi
            echo CACHE_END
            echo HEARTBEAT_BEGIN
            if [ -n "${'$'}HB" ]; then base64 "${'$'}HB" 2>/dev/null; fi
            echo HEARTBEAT_END
        """.trimIndent()
    }

    fun parse(output: String): CloudLiveProbe {
        var bootId = ""
        var lspd = false
        var cachePath = ""
        var hbPath = ""
        val processes = ArrayList<CloudProcess>()
        val cacheB64 = StringBuilder()
        val hbB64 = StringBuilder()
        var section = ""
        for (raw in output.lineSequence()) {
            val line = raw.trimEnd('\r')
            when (line) {
                "PIDS_BEGIN" -> { section = "pids"; continue }
                "PIDS_END" -> { section = ""; continue }
                "CACHE_BEGIN" -> { section = "cache"; continue }
                "CACHE_END" -> { section = ""; continue }
                "HEARTBEAT_BEGIN" -> { section = "heartbeat"; continue }
                "HEARTBEAT_END" -> { section = ""; continue }
            }
            when (section) {
                "pids" -> if (line.startsWith("P=")) {
                    val rest = line.removePrefix("P=")
                    val bar = rest.indexOf('|')
                    if (bar > 0) {
                        val pid = rest.substring(0, bar).toIntOrNull()
                        val name = rest.substring(bar + 1).trim()
                        if (pid != null && pid > 0) processes.add(CloudProcess(pid, name))
                    }
                }
                "cache" -> if (line.isNotEmpty() && line.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }) cacheB64.append(line)
                "heartbeat" -> if (line.isNotEmpty() && line.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }) hbB64.append(line)
                else -> when {
                    line.startsWith("BOOT=") -> bootId = line.removePrefix("BOOT=").trim()
                    line.startsWith("LSPD=") -> lspd = line.removePrefix("LSPD=").trim() == "1"
                    line.startsWith("CACHE_PATH=") -> cachePath = line.removePrefix("CACHE_PATH=").trim()
                    line.startsWith("HB_PATH=") -> hbPath = line.removePrefix("HB_PATH=").trim()
                }
            }
        }
        val cacheXml = decodeBase64(cacheB64.toString())
        val hbText = decodeBase64(hbB64.toString())
        return CloudLiveProbe(
            rootAvailable = true,
            bootId = bootId,
            lspdInstalled = lspd,
            processes = processes,
            cacheCode = cacheXml?.let { CloudReset.readCode(it) },
            cacheFound = cachePath.isNotEmpty() && cacheXml != null,
            heartbeat = CloudHeartbeat.parse(hbText),
            heartbeatFound = hbPath.isNotEmpty() && hbText != null,
        )
    }

    private fun decodeBase64(text: String): String? {
        if (text.isEmpty()) return null
        return try {
            String(Base64.getDecoder().decode(text), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }
}
