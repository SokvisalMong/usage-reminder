package com.vizzy.usagereminder.data

import android.content.Context
import java.time.DayOfWeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _activeAccount = MutableStateFlow(readActiveAccount())
    val activeAccount: StateFlow<AccountId?> = _activeAccount.asStateFlow()

    fun update(settings: AppSettings) {
        val editor = prefs.edit()
        for ((accountId, windows) in settings.reminders) {
            for ((kind, enabled) in windows) {
                editor.putBoolean(reminderKey(accountId, kind), enabled)
            }
        }
        editor
            .putBoolean(KEY_ONLY_WHEN_HIT, settings.onlyWhenLimitHit)
            .putBoolean(KEY_INVERSE_USAGE, settings.inverseUsage)
            .putString(KEY_GAUGE_STYLE, settings.gaugeStyle.key)
            .putString(KEY_REFRESH_INTERVAL, settings.refreshInterval.key)
            .putBoolean(KEY_QUIET_HOURS_ENABLED, settings.quietHoursEnabled)
            .putInt(KEY_QUIET_START, settings.quietHoursStartMinute)
            .putInt(KEY_QUIET_END, settings.quietHoursEndMinute)
            .putStringSet(KEY_OFF_DAYS, settings.notificationOffDays.map { it.name }.toSet())
            .apply()
        _settings.value = settings
    }

    fun setActiveAccount(accountId: AccountId) {
        prefs.edit()
            .putString(KEY_ACTIVE_ACCOUNT, accountId.value)
            .remove(KEY_ACTIVE_PROVIDER)
            .apply()
        _activeAccount.value = accountId
    }

    fun clearAccount(accountId: AccountId) {
        val editor = prefs.edit()
        for (kind in WindowKind.entries) {
            editor.remove(reminderKey(accountId, kind))
        }
        if (prefs.getString(KEY_ACTIVE_ACCOUNT, null) == accountId.value ||
            prefs.getString(KEY_ACTIVE_PROVIDER, null) == accountId.value
        ) {
            editor.remove(KEY_ACTIVE_ACCOUNT)
            editor.remove(KEY_ACTIVE_PROVIDER)
        }
        editor.apply()
        _settings.value = read()
        _activeAccount.value = readActiveAccount()
    }

    fun reload() {
        _settings.value = read()
        _activeAccount.value = readActiveAccount()
    }

    private fun read(): AppSettings {
        val reminders = LinkedHashMap<AccountId, MutableMap<WindowKind, Boolean>>()
        for ((key, value) in prefs.all) {
            if (value !is Boolean) continue
            val (accountId, kind) = parseReminderKey(key) ?: continue
            reminders.getOrPut(accountId) { LinkedHashMap() }[kind] = value
        }
        // Older builds stored global reminder switches; they belong to the migrated Codex account.
        val legacyCodexId = AccountId.legacy(Provider.CODEX)
        val legacyCodex = reminders.getOrPut(legacyCodexId) { LinkedHashMap() }
        for (kind in WindowKind.entries) {
            if (kind in legacyCodex) continue
            val key = legacyKey(kind)
            if (prefs.contains(key)) legacyCodex[kind] = prefs.getBoolean(key, true)
        }
        if (legacyCodex.isEmpty()) reminders.remove(legacyCodexId)

        return AppSettings(
            reminders = reminders.mapValues { (_, windows) -> windows.toMap() },
            onlyWhenLimitHit = prefs.getBoolean(KEY_ONLY_WHEN_HIT, false),
            inverseUsage = prefs.getBoolean(KEY_INVERSE_USAGE, false),
            gaugeStyle = GaugeStyle.fromKey(prefs.getString(KEY_GAUGE_STYLE, null)) ?: GaugeStyle.RING,
            refreshInterval = RefreshInterval.fromKey(prefs.getString(KEY_REFRESH_INTERVAL, null)),
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_HOURS_ENABLED, false),
            quietHoursStartMinute = prefs.getInt(KEY_QUIET_START, DEFAULT_QUIET_START_MINUTE)
                .coerceIn(0, MINUTES_PER_DAY - 1),
            quietHoursEndMinute = prefs.getInt(KEY_QUIET_END, DEFAULT_QUIET_END_MINUTE)
                .coerceIn(0, MINUTES_PER_DAY - 1),
            notificationOffDays = readOffDays(),
        )
    }

    private fun readOffDays(): Set<DayOfWeek> {
        val stored = prefs.getStringSet(KEY_OFF_DAYS, null) ?: return emptySet()
        return stored.mapNotNull { name -> DayOfWeek.values().firstOrNull { it.name == name } }.toSet()
    }

    private fun parseReminderKey(key: String): Pair<AccountId, WindowKind>? {
        if (!key.startsWith(REMINDER_PREFIX)) return null
        val body = key.removePrefix(REMINDER_PREFIX)
        for (kind in WindowKind.entries) {
            val suffix = "_${kind.key}"
            if (body.endsWith(suffix) && body.length > suffix.length) {
                return AccountId(body.removeSuffix(suffix)) to kind
            }
        }
        return null
    }

    private fun reminderKey(accountId: AccountId, kind: WindowKind): String =
        "$REMINDER_PREFIX${accountId.value}_${kind.key}"

    private fun legacyKey(kind: WindowKind): String = when (kind) {
        WindowKind.FIVE_HOUR -> KEY_FIVE_HOUR
        WindowKind.WEEKLY -> KEY_WEEKLY
        WindowKind.MONTHLY -> KEY_MONTHLY
    }

    private fun readActiveAccount(): AccountId? {
        prefs.getString(KEY_ACTIVE_ACCOUNT, null)
            ?.takeIf { it.isNotBlank() }
            ?.let { return AccountId(it) }
        val legacy = Provider.fromKey(prefs.getString(KEY_ACTIVE_PROVIDER, null)) ?: return null
        return AccountId.legacy(legacy)
    }

    private companion object {
        const val PREFS_NAME = "settings"
        const val REMINDER_PREFIX = "notify_"
        const val KEY_FIVE_HOUR = "notify_five_hour"
        const val KEY_WEEKLY = "notify_weekly"
        const val KEY_MONTHLY = "notify_monthly"
        const val KEY_ONLY_WHEN_HIT = "only_when_limit_hit"
        const val KEY_INVERSE_USAGE = "inverse_usage"
        const val KEY_GAUGE_STYLE = "gauge_style"
        const val KEY_REFRESH_INTERVAL = "refresh_interval"
        const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled"
        const val KEY_QUIET_START = "quiet_hours_start_minute"
        const val KEY_QUIET_END = "quiet_hours_end_minute"
        const val KEY_OFF_DAYS = "notification_off_days"
        const val KEY_ACTIVE_ACCOUNT = "active_account"
        const val KEY_ACTIVE_PROVIDER = "active_provider"
    }
}
