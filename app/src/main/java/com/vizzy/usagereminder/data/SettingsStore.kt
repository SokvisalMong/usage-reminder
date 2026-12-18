package com.vizzy.usagereminder.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _activeProvider = MutableStateFlow(readActiveProvider())
    val activeProvider: StateFlow<Provider> = _activeProvider.asStateFlow()

    fun update(settings: AppSettings) {
        val editor = prefs.edit()
        for (provider in Provider.entries) {
            for (kind in provider.windows) {
                editor.putBoolean(
                    reminderKey(provider, kind),
                    settings.isReminderEnabled(provider, kind),
                )
            }
        }
        editor
            .putBoolean(KEY_ONLY_WHEN_HIT, settings.onlyWhenLimitHit)
            .putBoolean(KEY_INVERSE_USAGE, settings.inverseUsage)
            .apply()
        _settings.value = settings
    }

    fun setActiveProvider(provider: Provider) {
        prefs.edit().putString(KEY_ACTIVE_PROVIDER, provider.key).apply()
        _activeProvider.value = provider
    }

    fun reload() {
        _settings.value = read()
        _activeProvider.value = readActiveProvider()
    }

    private fun read(): AppSettings = AppSettings(
        reminders = Provider.entries.associateWith { provider ->
            provider.windows.associateWith { kind ->
                // Per-provider keys win; older global keys remain the fallback on upgrade.
                prefs.getBoolean(reminderKey(provider, kind), prefs.getBoolean(legacyKey(kind), true))
            }
        },
        onlyWhenLimitHit = prefs.getBoolean(KEY_ONLY_WHEN_HIT, false),
        inverseUsage = prefs.getBoolean(KEY_INVERSE_USAGE, false),
    )

    private fun reminderKey(provider: Provider, kind: WindowKind): String =
        "notify_${provider.key}_${kind.key}"

    private fun legacyKey(kind: WindowKind): String = when (kind) {
        WindowKind.FIVE_HOUR -> KEY_FIVE_HOUR
        WindowKind.WEEKLY -> KEY_WEEKLY
        WindowKind.MONTHLY -> KEY_MONTHLY
    }

    private fun readActiveProvider(): Provider =
        Provider.fromKey(prefs.getString(KEY_ACTIVE_PROVIDER, null)) ?: Provider.CODEX

    private companion object {
        const val PREFS_NAME = "settings"
        const val KEY_FIVE_HOUR = "notify_five_hour"
        const val KEY_WEEKLY = "notify_weekly"
        const val KEY_MONTHLY = "notify_monthly"
        const val KEY_ONLY_WHEN_HIT = "only_when_limit_hit"
        const val KEY_INVERSE_USAGE = "inverse_usage"
        const val KEY_ACTIVE_PROVIDER = "active_provider"
    }
}
