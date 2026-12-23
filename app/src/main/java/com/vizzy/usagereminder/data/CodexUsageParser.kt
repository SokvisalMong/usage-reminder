package com.vizzy.usagereminder.data

import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Parser for the ChatGPT Codex `/wham/usage` payload. Pure JVM (org.json) so it can be tested
 * without Android.
 */
object CodexUsageParser {
    private const val WEEKLY_THRESHOLD_SECONDS = 86_400.0
    private const val MILLIS_THRESHOLD = 1_000_000_000_000.0

    fun parse(body: String, nowMs: Long): ParsedUsage = parse(JSONObject(body), nowMs)

    fun parse(root: JSONObject, nowMs: Long): ParsedUsage {
        val rateLimit = root.optJSONObject("rate_limit")
        val windows = LinkedHashMap<WindowKind, WindowObservation>()
        if (rateLimit != null) {
            parseSlot(rateLimit.optJSONObject("primary_window"), slot = "primary", nowMs = nowMs)?.let { (kind, obs) ->
                windows.putIfAbsent(kind, obs)
            }
            parseSlot(rateLimit.optJSONObject("secondary_window"), slot = "secondary", nowMs = nowMs)?.let { (kind, obs) ->
                windows.putIfAbsent(kind, obs)
            }
        }
        val resetCredits = root.optJSONObject("rate_limit_reset_credits")
            ?.numberOrNull("available_count")
            ?.toInt()
            ?.coerceAtLeast(0)
        return ParsedUsage(
            planType = root.optStringOrNull("plan_type")?.lowercase(),
            windows = windows.entries.associate { (kind, observation) ->
                kind.key to ParsedWindow(id = kind.key, kind = kind, observation = observation)
            },
            resetCredits = resetCredits,
            limitReached = rateLimit?.boolOrNull("limit_reached"),
        )
    }

    private fun parseSlot(window: JSONObject?, slot: String, nowMs: Long): Pair<WindowKind, WindowObservation>? {
        if (window == null) return null
        val rawUsedPercent = window.numberOrNull("used_percent")
        val usedPercent = rawUsedPercent
            ?.let { it.roundToInt().coerceIn(0, 100) }
        val limitWindowSeconds = window.numberOrNull("limit_window_seconds")?.takeIf { it > 0.0 }
        val kind = when {
            limitWindowSeconds != null -> if (limitWindowSeconds >= WEEKLY_THRESHOLD_SECONDS) WindowKind.WEEKLY else WindowKind.FIVE_HOUR
            slot == "primary" -> WindowKind.FIVE_HOUR
            else -> WindowKind.WEEKLY
        }
        val resetAtMs = resolveResetAt(window, nowMs)
        if (usedPercent == null && resetAtMs == null) return null
        return kind to WindowObservation(
            usedPercent = usedPercent,
            resetAtMs = resetAtMs,
            hasUsage = rawUsedPercent != null && rawUsedPercent > 0.0,
            limitReached = (usedPercent ?: 0) >= 100,
        )
    }

    private fun resolveResetAt(window: JSONObject, nowMs: Long): Long? {
        val rawResetAt = window.numberOrNull("reset_at")
        val resetAtMs = when {
            rawResetAt != null -> if (rawResetAt > MILLIS_THRESHOLD) rawResetAt else rawResetAt * 1000.0
            else -> window.numberOrNull("reset_after_seconds")?.let { nowMs + it * 1000.0 }
        }
        return resetAtMs?.toLong()?.takeIf { it > nowMs }
    }
}
