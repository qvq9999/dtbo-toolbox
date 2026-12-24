package dev.dtbo.toolbox

import android.content.SharedPreferences
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LSPosed entry. Loaded only inside the scoped target process (static scope: com.oplus.cosa).
 * It does NOT run in the toolbox UI process.
 *
 * Re-implements the behaviour observed in the reference CosaSpoof 1.0.2 sample: intercept
 * android.os.SystemProperties String getters so reads of ro.boot.prjname return the configured
 * fake project number. Everything else is delegated to the original implementation.
 */
class CloudControlModule : XposedModule() {
    private val installed = AtomicBoolean(false)

    @Volatile
    private var fakePrjname: String = CloudCode.DEFAULT

    // SharedPreferencesImpl keeps listeners through weak references. Hold the listener here so
    // live preference changes are not silently lost after a GC while the target process lives.
    private var preferenceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        if (!installed.compareAndSet(false, true)) return
        try {
            val prefs = getRemotePreferences(PREFS_NAME)
            fakePrjname = sanitize(prefs.getString(KEY_PRJ, null))
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
                if (key == KEY_PRJ) fakePrjname = sanitize(sp.getString(KEY_PRJ, null))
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
            log(4, TAG, "Installed $count SystemProperties hooks for $TARGET_PACKAGE, fake_prjname=$fakePrjname")
        } catch (t: Throwable) {
            // Match the reference module: a transient failure may be retried on a later callback.
            installed.set(false)
            log(6, TAG, "Failed to install hooks for $TARGET_PACKAGE", t)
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

    companion object {
        private const val TAG = "DTBOToolbox/Cloud"
        private const val TARGET_PACKAGE = "com.oplus.cosa"
        private const val PREFS_NAME = "cosa_spoofer"
        private const val KEY_PRJ = "fake_prjname"
        private val METHOD_NAMES = setOf("get", "native_get", "native_get_with_shared_memory_device")
    }
}
