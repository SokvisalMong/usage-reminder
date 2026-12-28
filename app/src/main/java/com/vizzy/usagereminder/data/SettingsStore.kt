package com.vizzy.usagereminder.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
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
        editor.putString(KEY_REMINDERS, remindersToJson(settings.reminders))
        clearLegacyReminderKeys(editor)
        editor
            .putBoolean(KEY_ONLY_WHEN_HIT, settings.onlyWhenLimitHit)
            .putBoolean(KEY_INVERSE_USAGE, settings.inverseUsage)
            .putString(KEY_GAUGE_STYLE, settings.gaugeStyle.key)
            .putString(KEY_REFRESH_INTERVAL, settings.refreshInterval.key)
            .putBoolean(KEY_WIFI_ONLY, settings.wifiOnly)
            .putBoolean(KEY_BATTERY_NOT_LOW, settings.batteryNotLow)
            .putBoolean(KEY_CHARGING_ONLY, settings.chargingOnly)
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
        val remaining = readReminders() - accountId
        editor.putString(KEY_REMINDERS, remindersToJson(remaining))
        clearLegacyReminderKeys(editor)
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
        return AppSettings(
            reminders = readReminders(),
            onlyWhenLimitHit = prefs.getBoolean(KEY_ONLY_WHEN_HIT, false),
            inverseUsage = prefs.getBoolean(KEY_INVERSE_USAGE, false),
            gaugeStyle = GaugeStyle.fromKey(prefs.getString(KEY_GAUGE_STYLE, null)) ?: GaugeStyle.RING,
            refreshInterval = RefreshInterval.fromKey(prefs.getString(KEY_REFRESH_INTERVAL, null)),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, false),
            batteryNotLow = prefs.getBoolean(KEY_BATTERY_NOT_LOW, true),
            chargingOnly = prefs.getBoolean(KEY_CHARGING_ONLY, false),
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_HOURS_ENABLED, false),
            quietHoursStartMinute = prefs.getInt(KEY_QUIET_START, DEFAULT_QUIET_START_MINUTE)
                .coerceIn(0, MINUTES_PER_DAY - 1),
            quietHoursEndMinute = prefs.getInt(KEY_QUIET_END, DEFAULT_QUIET_END_MINUTE)
                .coerceIn(0, MINUTES_PER_DAY - 1),
            notificationOffDays = readOffDays(),
        )
    }

    private fun readReminders(): Map<AccountId, Map<String, Boolean>> {
        val stored = prefs.getString(KEY_REMINDERS, null)
        if (stored != null) return parseRemindersJson(stored)

        // Older builds stored one boolean per account/window key (`notify_<account>_<kind>`)
        // and an even older global set for Codex. Migrate them on read; the next update writes
        // the JSON map and removes the legacy keys.
        val reminders = LinkedHashMap<AccountId, MutableMap<String, Boolean>>()
        for ((key, value) in prefs.all) {
            if (value !is Boolean) continue
            val parsed = parseLegacyReminderKey(key) ?: continue
            val (accountId, windowId) = parsed
            reminders.getOrPut(accountId) { LinkedHashMap() }[windowId] = value
        }
        val legacyCodexId = AccountId.legacy(Provider.CODEX)
        val legacyCodex = reminders.getOrPut(legacyCodexId) { LinkedHashMap() }
        for (kind in WindowKind.entries) {
            if (kind.key in legacyCodex) continue
            val key = legacyKey(kind)
            if (prefs.contains(key)) legacyCodex[kind.key] = prefs.getBoolean(key, true)
        }
        if (legacyCodex.isEmpty()) reminders.remove(legacyCodexId)
        return reminders.mapValues { (_, windows) -> windows.toMap() }
    }

    private fun parseRemindersJson(stored: String): Map<AccountId, Map<String, Boolean>> {
        return try {
            val root = JSONObject(stored)
            val result = LinkedHashMap<AccountId, Map<String, Boolean>>()
            val accountKeys = root.keys()
            while (accountKeys.hasNext()) {
                val accountKey = accountKeys.next()
                val windowsObj = root.optJSONObject(accountKey) ?: continue
                val windows = LinkedHashMap<String, Boolean>()
                val windowKeys = windowsObj.keys()
                while (windowKeys.hasNext()) {
                    val windowKey = windowKeys.next()
                    if (windowsObj.has(windowKey) && windowsObj.opt(windowKey) is Boolean) {
                        windows[windowKey] = windowsObj.optBoolean(windowKey)
                    }
                }
                if (windows.isNotEmpty()) {
                    result[AccountId(accountKey)] = windows
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun remindersToJson(reminders: Map<AccountId, Map<String, Boolean>>): String {
        val root = JSONObject()
        reminders.forEach { (accountId, windows) ->
            if (windows.isEmpty()) return@forEach
            val windowsObj = JSONObject()
            windows.forEach { (windowId, enabled) -> windowsObj.put(windowId, enabled) }
            root.put(accountId.value, windowsObj)
        }
        return root.toString()
    }

    private fun clearLegacyReminderKeys(editor: SharedPreferences.Editor) {
        val keys = prefs.all.keys.filter { key ->
            key.startsWith(REMINDER_PREFIX) || key in LEGACY_GLOBAL_KEYS
        }
        keys.forEach { editor.remove(it) }
    }

    private fun readOffDays(): Set<DayOfWeek> {
        val stored = prefs.getStringSet(KEY_OFF_DAYS, null) ?: return emptySet()
        return stored.mapNotNull { name -> DayOfWeek.values().firstOrNull { it.name == name } }.toSet()
    }

    private fun parseLegacyReminderKey(key: String): Pair<AccountId, String>? {
        if (!key.startsWith(REMINDER_PREFIX)) return null
        val body = key.removePrefix(REMINDER_PREFIX)
        for (kind in WindowKind.entries) {
            val suffix = "_${kind.key}"
            if (body.endsWith(suffix) && body.length > suffix.length) {
                return AccountId(body.removeSuffix(suffix)) to kind.key
            }
        }
        return null
    }

    private fun legacyKey(kind: WindowKind): String = "$REMINDER_PREFIX${kind.key}"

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
        val LEGACY_GLOBAL_KEYS = setOf(
            "${REMINDER_PREFIX}${WindowKind.FIVE_HOUR.key}",
            "${REMINDER_PREFIX}${WindowKind.WEEKLY.key}",
            "${REMINDER_PREFIX}${WindowKind.MONTHLY.key}",
        )
        const val KEY_REMINDERS = "reminders_json"
        const val KEY_ONLY_WHEN_HIT = "only_when_limit_hit"
        const val KEY_INVERSE_USAGE = "inverse_usage"
        const val KEY_GAUGE_STYLE = "gauge_style"
        const val KEY_REFRESH_INTERVAL = "refresh_interval"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_BATTERY_NOT_LOW = "battery_not_low"
        const val KEY_CHARGING_ONLY = "charging_only"
        const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled"
        const val KEY_QUIET_START = "quiet_hours_start_minute"
        const val KEY_QUIET_END = "quiet_hours_end_minute"
        const val KEY_OFF_DAYS = "notification_off_days"
        const val KEY_ACTIVE_ACCOUNT = "active_account"
        const val KEY_ACTIVE_PROVIDER = "active_provider"
    }
}
