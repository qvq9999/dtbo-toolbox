package dev.dtbo.toolbox

import android.content.Context

/** Persistent app-level toggles stored alongside the DTBO export destination. */
object AppSettings {
    private const val PREFS_NAME = "dtbo_settings"
    private const val KEY_BACKUP_BEFORE_FLASH = "backup_before_flash"

    fun backupBeforeFlash(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_BACKUP_BEFORE_FLASH, true)

    fun setBackupBeforeFlash(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_BACKUP_BEFORE_FLASH, enabled)
            .apply()
    }
}
