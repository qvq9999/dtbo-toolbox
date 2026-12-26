package dev.dtbo.toolbox

import android.app.Application
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Bridge to the LSPosed framework service (libxposed service API 101/102).
 *
 * LSPosed delivers this binder to the module app through the exported
 * `${applicationId}.XposedService` provider (declared by the service library) once the module
 * is enabled. It is the official channel to read the module scope and to write the remote
 * preferences the in-target hook reads with `getRemotePreferences`.
 */
object LsposedBridge : XposedServiceHelper.OnServiceListener {
    private val observers = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    private var service: XposedService? = null

    val connected: Boolean get() = service != null

    /** Must be called once, from Application.onCreate. */
    fun install(application: Application) {
        XposedServiceHelper.registerListener(this)
    }

    fun addObserver(observer: () -> Unit) { observers.add(observer) }
    fun removeObserver(observer: () -> Unit) { observers.remove(observer) }

    override fun onServiceBind(service: XposedService) {
        this.service = service
        notifyChanged()
    }

    override fun onServiceDied(service: XposedService) {
        if (this.service === service) this.service = null
        notifyChanged()
    }

    private fun notifyChanged() {
        for (observer in observers) runCatching { observer() }
    }

    /** Blocking binder calls: invoke from a background dispatcher. */
    fun query(): LsposedServiceInfo? {
        val s = service ?: return null
        return try {
            // Lint's XposedNewApi check recognises guards on a value named `apiVersion`.
            val apiVersion = s.apiVersion
            // API 102+: the framework reports the processes it has really hooked right now.
            // Older (API 101) frameworks do not implement this call, so never touch it there.
            val targets = if (apiVersion >= 102) try {
                s.runningTargets.map { t ->
                    CloudTargetInfo(
                        pid = t.pid,
                        uid = t.uid,
                        processName = t.processName,
                        state = t.state.name,
                        loadedVersionCode = t.loadedVersionCode,
                    )
                }
            } catch (_: Throwable) {
                null
            } else null
            LsposedServiceInfo(
                apiVersion = apiVersion,
                frameworkName = s.frameworkName,
                frameworkVersion = s.frameworkVersion,
                frameworkVersionCode = s.frameworkVersionCode,
                properties = s.frameworkProperties,
                scope = s.scope.toList(),
                runningTargets = targets,
            )
        } catch (_: Throwable) {
            null
        }
    }

    /** Blocking binder call: the value the hook reads from getRemotePreferences(group). */
    fun readFakePrjname(): String? {
        val s = service ?: return null
        return try {
            s.getRemotePreferences(CloudControl.PREFS_GROUP).getString(CloudControl.KEY_PRJ, null)
        } catch (_: Throwable) {
            null
        }
    }

    /** Blocking binder call: write the hook's remote preference through the framework service. */
    fun writeFakePrjname(code: String): Boolean {
        val s = service ?: return false
        return try {
            s.getRemotePreferences(CloudControl.PREFS_GROUP)
                .edit().putString(CloudControl.KEY_PRJ, code).commit()
        } catch (_: Throwable) {
            false
        }
    }
}
