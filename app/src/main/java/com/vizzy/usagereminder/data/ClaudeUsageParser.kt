package com.vizzy.usagereminder.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import kotlin.math.roundToInt

/**
 * Parser for Claude's OAuth usage endpoint (`GET /api/oauth/usage`).
 *
 * The account-wide 5-hour and weekly windows arrive as `five_hour` and `seven_day`
 * `{ utilization, resets_at }` buckets. Newer payloads may instead carry the same two limits
 * in `limits[]` as `kind: "session"` and `kind: "weekly_all"`; those rows are used when the
 * legacy bucket is missing or null. Pure JVM so it can be unit tested.
 */
object ClaudeUsageParser {
    private val MAX_MULTIPLIER = Regex("max_(\\d+x)", RegexOption.IGNORE_CASE)

    fun parse(body: String, nowMs: Long): ParsedUsage {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            throw UsageParseException("Claude returned invalid JSON.")
        }
        return parse(root, nowMs)
    }

    fun parse(root: JSONObject, nowMs: Long): ParsedUsage {
        val limitEntries = parseLimitEntries(root.optJSONArray("limits"))
        val fiveHour = parseBucket(root.optJSONObject("five_hour"))
            ?: limitEntries.firstOrNull { it.kind == "session" }?.bucket
        val sevenDay = parseBucket(root.optJSONObject("seven_day"))
            ?: limitEntries.firstOrNull { it.kind == "weekly_all" }?.bucket
        val windows = LinkedHashMap<WindowKind, WindowObservation>()
        fiveHour?.let { windows[WindowKind.FIVE_HOUR] = it.toObservation(nowMs) }
        sevenDay?.let { windows[WindowKind.WEEKLY] = it.toObservation(nowMs) }
        return ParsedUsage(
            planType = null,
            windows = windows.entries.associate { (kind, observation) ->
                kind.key to ParsedWindow(id = kind.key, kind = kind, observation = observation)
            },
            resetCredits = null,
            limitReached = windows.values.any { it.limitReached },
        )
    }

    /**
     * Subscription plan label from a `/api/oauth/profile` response (`Pro`, `Max 5x`, `Team`,
     * `Enterprise`). Follows the reference mapping: the organization type names the plan and
     * the rate-limit tier contributes a multiplier.
     */
    fun profilePlan(profile: JSONObject?): String? {
        val organization = profile?.optJSONObject("organization") ?: return null
        val type = organization.optStringOrNull("organization_type")?.lowercase()
        val tier = organization.optStringOrNull("rate_limit_tier")
        val multiplier = tier?.let { MAX_MULTIPLIER.find(it)?.groupValues?.getOrNull(1)?.lowercase() }
        val plan = when (type) {
            "claude_max" -> "Max"
            "claude_pro" -> "Pro"
            "claude_team" -> "Team"
            "claude_enterprise" -> "Enterprise"
            else -> if (multiplier != null) "Max" else null
        } ?: return null
        return if (multiplier != null) "$plan $multiplier" else plan
    }

    fun profilePlan(body: String): String? = try {
        profilePlan(JSONObject(body))
    } catch (_: Exception) {
        null
    }

    private data class Bucket(val utilization: Double?, val resetsAtMs: Long?)

    private data class LimitEntry(val kind: String, val bucket: Bucket)

    private fun parseBucket(bucket: JSONObject?): Bucket? {
        if (bucket == null) return null
        val utilization = bucket.numberOrNull("utilization")
        val resetsAt = parseTimestamp(bucket.optStringOrNull("resets_at"))
        if (utilization == null && resetsAt == null) return null
        return Bucket(utilization, resetsAt)
    }

    private fun parseLimitEntries(raw: JSONArray?): List<LimitEntry> {
        if (raw == null) return emptyList()
        val entries = mutableListOf<LimitEntry>()
        for (index in 0 until raw.length()) {
            val entry = raw.optJSONObject(index) ?: continue
            val kind = entry.optStringOrNull("kind") ?: continue
            if (kind != "session" && kind != "weekly_all") continue
            val bucket = Bucket(
                utilization = entry.numberOrNull("percent"),
                resetsAtMs = parseTimestamp(entry.optStringOrNull("resets_at")),
            )
            if (bucket.utilization == null && bucket.resetsAtMs == null) continue
            entries += LimitEntry(kind, bucket)
        }
        return entries
    }

    private fun Bucket.toObservation(nowMs: Long): WindowObservation {
        val rawPercent = utilization
        val usedPercent = rawPercent?.roundToInt()?.coerceIn(0, 100)
        return WindowObservation(
            usedPercent = usedPercent,
            resetAtMs = resetsAtMs?.takeIf { it > nowMs },
            hasUsage = rawPercent != null && rawPercent > 0.0,
            limitReached = usedPercent != null && usedPercent >= 100,
        )
    }

    private fun parseTimestamp(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(value).toInstant().toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }
}
