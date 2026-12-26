package dev.dtbo.toolbox

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private lateinit var appState: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ToolboxApplication
        val state = app.obtainState()
        if (savedInstanceState != null && !state.initialized) state.attachSavedState(savedInstanceState)
        appState = state
        val initialUri = if (savedInstanceState == null) intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data else null
        setContent {
            AppRoot(state, initialUri)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::appState.isInitialized) appState.onAppResumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val uri = intent.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        if (::appState.isInitialized) appState.importUri(uri)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::appState.isInitialized) appState.saveToSavedState(outState)
    }

    override fun onDestroy() {
        if (::appState.isInitialized && isFinishing) {
            (application as ToolboxApplication).discardState()
        }
        super.onDestroy()
    }
}
