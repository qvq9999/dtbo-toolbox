package dev.dtbo.toolbox

import android.content.SharedPreferences
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LSPosed entry. Loaded only inside the scoped target process (static scope: com.oplus.cosa).
 * It does NOT run in the toolbox UI process.
 *
 * Re-implements the behaviour observed in the reference CosaSpoof 1.0.2 sample: intercept
 * android.os.SystemProperties String getters so reads of ro.boot.prjname return the configured
 * fake project number. Everything else is delegated to the original implementation.
 *
 * After installing the hooks it writes a small heartbeat into the cloud app's own files dir
 * (dtbo_cloud_status.txt) so the toolbox UI can show whether the hook is really active, in which
 * process, and which value it returns. The UI reads it through root.
 */
class CloudControlModule : XposedModule() {
    private val installed = AtomicBoolean(false)

    @Volatile
    private var fakePrjname: String = CloudCode.DEFAULT

    @Volatile
    private var hookCount: Int = 0

    @Volatile
    private var processName: String = ""

    @Volatile
    private var dataDir: String? = null

    @Volatile
    private var bootId: String = ""

    // SharedPreferencesImpl keeps listeners through weak references. Hold the listener here so
    // live preference changes are not silently lost after a GC while the target process lives.
    private var preferenceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != CloudControl.TARGET_PACKAGE) return
        if (!installed.compareAndSet(false, true)) return
        dataDir = param.applicationInfo.dataDir
        bootId = readBootId()
        try {
            val prefs = getRemotePreferences(CloudControl.PREFS_GROUP)
            fakePrjname = sanitize(prefs.getString(CloudControl.KEY_PRJ, null))
            preferenceListener?.let { old ->
                runCatching { prefs.unregisterOnSharedPreferenceChangeListener(old) }
            }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
                if (key == CloudControl.KEY_PRJ) {
                    fakePrjname = sanitize(sp.getString(CloudControl.KEY_PRJ, null))
                    writeHeartbeat(null)
                }
            }
            preferenceListener = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)
            val sysProps = Class.forName("android.os.SystemProperties", false, param.classLoader)
            var count = 0
            for (m in sysProps.declaredMethods) {
                if (!isCandidate(m)) continue
                hook(m).intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val arg0 = chain.getArgs().firstOrNull() as? String
                        if (arg0 == "ro.boot.prjname") return fakePrjname
                        return chain.proceed()
                    }
                })
                deoptimizeIfPossible(m)
                count++
            }
            hookCount = count
            writeHeartbeat(null)
            log(4, TAG, "Installed $count SystemProperties hooks for ${CloudControl.TARGET_PACKAGE}, fake_prjname=$fakePrjname")
        } catch (t: Throwable) {
            // Match the reference module: a transient failure may be retried on a later callback.
            installed.set(false)
            hookCount = 0
            writeHeartbeat(t)
            log(6, TAG, "Failed to install hooks for ${CloudControl.TARGET_PACKAGE}", t)
        }
    }

    private fun deoptimizeIfPossible(method: Method) {
        try {
            if (!deoptimize(method)) {
                log(4, TAG, "Deoptimize returned false for ${method.name}; continuing with hook")
            }
        } catch (t: Throwable) {
            log(4, TAG, "Deoptimize failed for ${method.name}; continuing with hook", t)
        }
    }

    private fun isCandidate(m: Method): Boolean {
        if (m.returnType != String::class.java) return false
        if (m.name !in METHOD_NAMES) return false
        val pts = m.parameterTypes
        return pts.isNotEmpty() && pts[0] == String::class.java
    }

    private fun sanitize(v: String?): String = CloudCode.sanitize(v)

    private fun readBootId(): String = try {
        File("/proc/sys/kernel/random/boot_id").readText().trim()
    } catch (_: Throwable) {
        ""
    }

    /** Files dir candidates: the app's own data dir first, then the canonical CE/DE paths. */
    private fun heartbeatDirs(): List<File> {
        val userId = android.os.Process.myUid() / 100_000
        val roots = LinkedHashSet<String>()
        dataDir?.takeIf { it.isNotBlank() }?.let { roots.add(it) }
        roots.add("/data/user/$userId/${CloudControl.TARGET_PACKAGE}")
        roots.add("/data/data/${CloudControl.TARGET_PACKAGE}")
        roots.add("/data/user_de/$userId/${CloudControl.TARGET_PACKAGE}")
        return roots.map { File(it, "files") }
    }

    /**
     * Records the real state of the hooks in the cloud app's files dir. The toolbox UI reads this
     * file via root to tell whether the hook is loaded, in which process, and which code it returns.
     */
    @Synchronized
    private fun writeHeartbeat(error: Throwable?) {
        val heartbeat = CloudHeartbeat(
            bootId = bootId,
            pid = android.os.Process.myPid(),
            timeMs = System.currentTimeMillis(),
            hookCount = hookCount,
            fakePrjname = fakePrjname,
            frameworkName = frameworkCall { getFrameworkName() },
            frameworkVersion = frameworkCall { getFrameworkVersion() },
            apiVersion = runCatching { getApiVersion() }.getOrDefault(0),
            processName = processName,
            error = error?.let { CloudHeartbeat.oneLine(it.javaClass.simpleName + ": " + (it.message ?: "")) },
        ).encode()
        for (dir in heartbeatDirs()) {
            try {
                if (!dir.isDirectory && !dir.mkdirs()) continue
                val target = File(dir, CloudControl.HEARTBEAT_FILE)
                val tmp = File(dir, CloudControl.HEARTBEAT_FILE + ".tmp")
                tmp.writeText(heartbeat)
                if (!tmp.renameTo(target)) {
                    target.writeText(heartbeat)
                    tmp.delete()
                }
                return
            } catch (_: Throwable) {
                // Try the next candidate directory.
            }
        }
        log(5, TAG, "Unable to write cloud heartbeat (no writable data dir)")
    }

    private inline fun frameworkCall(block: () -> String): String = try {
        block()
    } catch (_: Throwable) {
        ""
    }

    companion object {
        private const val TAG = "DTBOToolbox/Cloud"
        private val METHOD_NAMES = setOf("get", "native_get", "native_get_with_shared_memory_device")
    }
}
