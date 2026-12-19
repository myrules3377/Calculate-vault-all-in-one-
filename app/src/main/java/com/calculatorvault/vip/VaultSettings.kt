package com.calculatorvault.vip

import android.content.Context
import android.content.SharedPreferences

/**
 * Small device-local settings store. Preferences contain no PIN, vault key,
 * or private media content.
 */
internal class VaultSettings(context: Context) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences("calculator_vault_settings", Context.MODE_PRIVATE)

    var autoLockEnabled: Boolean
        get() = preferences.getBoolean(KEY_AUTO_LOCK, true)
        set(value) { preferences.edit().putBoolean(KEY_AUTO_LOCK, value).apply() }

    var backupReminderEnabled: Boolean
        get() = preferences.getBoolean(KEY_BACKUP_REMINDER, true)
        set(value) { preferences.edit().putBoolean(KEY_BACKUP_REMINDER, value).apply() }

    var lastBackupAt: Long
        get() = preferences.getLong(KEY_LAST_BACKUP_AT, 0L)
        set(value) { preferences.edit().putLong(KEY_LAST_BACKUP_AT, value).apply() }

    var lastRestoreAt: Long
        get() = preferences.getLong(KEY_LAST_RESTORE_AT, 0L)
        set(value) { preferences.edit().putLong(KEY_LAST_RESTORE_AT, value).apply() }

    companion object {
        private const val KEY_AUTO_LOCK = "auto_lock_enabled"
        private const val KEY_BACKUP_REMINDER = "backup_reminder_enabled"
        private const val KEY_LAST_BACKUP_AT = "last_backup_at"
        private const val KEY_LAST_RESTORE_AT = "last_restore_at"
    }
}
