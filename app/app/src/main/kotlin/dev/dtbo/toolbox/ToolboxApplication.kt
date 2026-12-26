package dev.dtbo.toolbox

import android.app.Application

/**
 * Keeps the in-memory editing session for the lifetime of the process/task. Android may recreate
 * the Activity when the app returns from launcher; reusing this instance avoids re-probing the
 * device, reloading the image or rebuilding the plan. It is discarded only when the task finishes
 * (Back / removed from recents), so a later fresh launch cannot resurrect the old session.
 */
class ToolboxApplication : Application() {
    private var appState: AppState? = null

    override fun onCreate() {
        super.onCreate()
        // Receive the LSPosed framework service binder as soon as the module is enabled.
        LsposedBridge.install(this)
    }

    fun obtainState(): AppState = appState ?: AppState(applicationContext).also { appState = it }

    fun discardState() {
        appState?.disposeForTaskRemoval()
        appState = null
    }
}
