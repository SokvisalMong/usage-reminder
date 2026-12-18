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
        prefs.edit()
            .putBoolean(KEY_FIVE_HOUR, settings.notifyFiveHour)
            .putBoolean(KEY_WEEKLY, settings.notifyWeekly)
            .putBoolean(KEY_MONTHLY, settings.notifyMonthly)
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
        notifyFiveHour = prefs.getBoolean(KEY_FIVE_HOUR, true),
        notifyWeekly = prefs.getBoolean(KEY_WEEKLY, true),
        notifyMonthly = prefs.getBoolean(KEY_MONTHLY, true),
        onlyWhenLimitHit = prefs.getBoolean(KEY_ONLY_WHEN_HIT, false),
        inverseUsage = prefs.getBoolean(KEY_INVERSE_USAGE, false),
    )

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
