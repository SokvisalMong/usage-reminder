package com.vizzy.usagereminder.data

import android.content.Context
import org.json.JSONObject

/**
 * Persists the last usage snapshot for each provider. Older app versions stored a single
 * Codex snapshot under `snapshot`; that blob is migrated to the Codex entry on first read.
 */
class UsageStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun load(provider: Provider): UsageSnapshot = synchronized(lock) {
        readAll()[provider] ?: UsageSnapshot()
    }

    fun loadAll(): Map<Provider, UsageSnapshot> = synchronized(lock) { readAll() }

    fun update(provider: Provider, transform: (UsageSnapshot) -> UsageSnapshot): UsageSnapshot = synchronized(lock) {
        val all = readAll().toMutableMap()
        val next = transform(all[provider] ?: UsageSnapshot())
        all[provider] = next
        writeAll(all)
        next
    }

    fun clear(provider: Provider) = synchronized(lock) {
        val all = readAll().toMutableMap()
        if (all.remove(provider) != null) {
            if (all.isEmpty()) {
                prefs.edit().remove(KEY_SNAPSHOTS).remove(KEY_LEGACY_SNAPSHOT).apply()
            } else {
                writeAll(all)
            }
        }
    }

    fun clearAll() = synchronized(lock) {
        prefs.edit().remove(KEY_SNAPSHOTS).remove(KEY_LEGACY_SNAPSHOT).apply()
    }

    private fun readAll(): Map<Provider, UsageSnapshot> {
        val rawMap = prefs.getString(KEY_SNAPSHOTS, null)
        if (rawMap != null) {
            return try {
                parseSnapshots(JSONObject(rawMap))
            } catch (_: Exception) {
                emptyMap()
            }
        }
        val legacyRaw = prefs.getString(KEY_LEGACY_SNAPSHOT, null) ?: return emptyMap()
        return try {
            val legacy = snapshotFromJson(JSONObject(legacyRaw))
            val migrated = mapOf(Provider.CODEX to legacy)
            writeAll(migrated)
            prefs.edit().remove(KEY_LEGACY_SNAPSHOT).apply()
            migrated
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeAll(snapshots: Map<Provider, UsageSnapshot>) {
        val root = JSONObject()
        snapshots.forEach { (provider, snapshot) -> root.put(provider.key, snapshotToJson(snapshot)) }
        prefs.edit().putString(KEY_SNAPSHOTS, root.toString()).apply()
    }

    private fun parseSnapshots(root: JSONObject): Map<Provider, UsageSnapshot> {
        val result = LinkedHashMap<Provider, UsageSnapshot>()
        for (provider in Provider.entries) {
            val obj = root.optJSONObject(provider.key) ?: continue
            result[provider] = snapshotFromJson(obj)
        }
        return result
    }

    private fun snapshotToJson(s: UsageSnapshot): JSONObject = JSONObject().apply {
        s.planType?.let { put("planType", it) }
        s.email?.let { put("email", it) }
        s.resetCredits?.let { put("resetCredits", it) }
        s.lastUpdatedAtMs?.let { put("lastUpdatedAtMs", it) }
        s.lastError?.let { put("lastError", it) }
        val windowsJson = JSONObject()
        s.windows.forEach { (kind, w) ->
            val o = JSONObject()
            w.usedPercent?.let { o.put("usedPercent", it) }
            w.resetAtMs?.let { o.put("resetAtMs", it) }
            w.notifiedResetAtMs?.let { o.put("notifiedResetAtMs", it) }
            o.put("hitLimit", w.hitLimit)
            o.put("hasUsage", w.hasUsage)
            windowsJson.put(kind.key, o)
        }
        put("windows", windowsJson)
    }

    private fun snapshotFromJson(o: JSONObject): UsageSnapshot {
        val windows = LinkedHashMap<WindowKind, WindowState>()
        val windowsJson = o.optJSONObject("windows")
        if (windowsJson != null) {
            for (kind in WindowKind.entries) {
                val w = windowsJson.optJSONObject(kind.key) ?: continue
                val usedPercent = w.intOrNull("usedPercent")
                val hitLimit = w.optBoolean("hitLimit", false)
                windows[kind] = WindowState(
                    kind = kind,
                    usedPercent = usedPercent,
                    resetAtMs = w.longOrNull("resetAtMs"),
                    notifiedResetAtMs = w.longOrNull("notifiedResetAtMs"),
                    hitLimit = hitLimit,
                    hasUsage = w.optBoolean("hasUsage", (usedPercent ?: 0) > 0 || hitLimit),
                )
            }
        }
        return UsageSnapshot(
            planType = o.optStringOrNull("planType"),
            email = o.optStringOrNull("email"),
            windows = windows,
            resetCredits = o.intOrNull("resetCredits"),
            lastUpdatedAtMs = o.longOrNull("lastUpdatedAtMs"),
            lastError = o.optStringOrNull("lastError"),
        )
    }

    private companion object {
        const val PREFS_NAME = "usage_state"
        const val KEY_SNAPSHOTS = "snapshots"
        const val KEY_LEGACY_SNAPSHOT = "snapshot"
    }
}
