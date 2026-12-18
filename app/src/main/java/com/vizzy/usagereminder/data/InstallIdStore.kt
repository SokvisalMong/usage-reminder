package com.vizzy.usagereminder.data

import android.content.Context
import java.util.UUID

/**
 * Persistent per-install UUID sent as `x-opencode-session` on OpenCode Go usage requests.
 * The upstream endpoint expects background polls to carry a stable session identifier.
 */
class InstallIdStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun getOrCreate(): String = synchronized(lock) {
        val existing = prefs.getString(KEY_INSTALL_ID, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_ID, created).apply()
        created
    }

    private companion object {
        const val PREFS_NAME = "install_state"
        const val KEY_INSTALL_ID = "install_id"
    }
}
