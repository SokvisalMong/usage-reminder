package com.vizzy.usagereminder.data

import android.content.Context
import org.json.JSONObject

/**
 * Persists the last usage snapshot for each connected account. Older app versions stored a
 * single Codex snapshot under `snapshot`; that blob is migrated to the legacy Codex account id
 * on first read. Provider-keyed snapshot maps from the single-account-per-provider era already
 * use the same keys as the legacy account ids, so they read directly as account snapshots.
 */
class UsageStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun load(accountId: AccountId): UsageSnapshot = synchronized(lock) {
        readAll()[accountId] ?: UsageSnapshot()
    }

    fun loadAll(): Map<AccountId, UsageSnapshot> = synchronized(lock) { readAll() }

    fun update(accountId: AccountId, transform: (UsageSnapshot) -> UsageSnapshot): UsageSnapshot = synchronized(lock) {
        val all = readAll().toMutableMap()
        val next = transform(all[accountId] ?: UsageSnapshot())
        all[accountId] = next
        writeAll(all)
        next
    }

    fun clear(accountId: AccountId) = synchronized(lock) {
        val all = readAll().toMutableMap()
        if (all.remove(accountId) != null) {
            if (all.isEmpty()) {
                prefs.edit().remove(KEY_SNAPSHOTS).remove(KEY_LEGACY_SNAPSHOT).apply()
            } else {
                writeAll(all)
            }
        }
    }

    private fun readAll(): Map<AccountId, UsageSnapshot> {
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
            val legacyId = AccountId.legacy(Provider.CODEX)
            val legacy = snapshotFromJson(JSONObject(legacyRaw))
            val migrated = mapOf(legacyId to legacy)
            writeAll(migrated)
            prefs.edit().remove(KEY_LEGACY_SNAPSHOT).apply()
            migrated
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeAll(snapshots: Map<AccountId, UsageSnapshot>) {
        val root = JSONObject()
        snapshots.forEach { (accountId, snapshot) -> root.put(accountId.value, snapshotToJson(snapshot)) }
        prefs.edit().putString(KEY_SNAPSHOTS, root.toString()).apply()
    }

    private fun parseSnapshots(root: JSONObject): Map<AccountId, UsageSnapshot> {
        val result = LinkedHashMap<AccountId, UsageSnapshot>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = root.optJSONObject(key) ?: continue
            result[AccountId(key)] = snapshotFromJson(obj)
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
        s.windows.values.forEach { w ->
            val windowId = w.id.ifBlank { w.kind.key }
            val o = JSONObject()
            o.put("kind", w.kind.key)
            w.groupName?.let { o.put("groupName", it) }
            o.put("order", w.order)
            w.usedPercent?.let { o.put("usedPercent", it) }
            w.resetAtMs?.let { o.put("resetAtMs", it) }
            w.notifiedResetAtMs?.let { o.put("notifiedResetAtMs", it) }
            o.put("hitLimit", w.hitLimit)
            o.put("hasUsage", w.hasUsage)
            windowsJson.put(windowId, o)
        }
        put("windows", windowsJson)
    }

    private fun snapshotFromJson(o: JSONObject): UsageSnapshot {
        val windows = LinkedHashMap<String, WindowState>()
        val windowsJson = o.optJSONObject("windows")
        if (windowsJson != null) {
            val keys = windowsJson.keys()
            while (keys.hasNext()) {
                val windowId = keys.next()
                val w = windowsJson.optJSONObject(windowId) ?: continue
                val kind = WindowKind.fromKey(w.optStringOrNull("kind"))
                    ?: WindowKind.fromKey(windowId)
                    ?: continue
                val usedPercent = w.intOrNull("usedPercent")
                val hitLimit = w.optBoolean("hitLimit", false)
                windows[windowId] = WindowState(
                    kind = kind,
                    usedPercent = usedPercent,
                    resetAtMs = w.longOrNull("resetAtMs"),
                    notifiedResetAtMs = w.longOrNull("notifiedResetAtMs"),
                    hitLimit = hitLimit,
                    hasUsage = w.optBoolean("hasUsage", (usedPercent ?: 0) > 0 || hitLimit),
                    id = windowId,
                    groupName = w.optStringOrNull("groupName"),
                    order = w.intOrNull("order") ?: kind.ordinal,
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
