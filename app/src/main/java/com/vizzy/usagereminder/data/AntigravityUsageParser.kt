package com.vizzy.usagereminder.data

import org.json.JSONObject
import java.time.OffsetDateTime
import kotlin.math.roundToInt

/**
 * Parser for the official Antigravity CLI's `agy usage --json` output.
 *
 * The CLI prints structured quota buckets under `command.data.groups[]`. Each bucket carries a
 * stable `id`, a `window` (`5h`, `weekly`), a `remaining_fraction` in 0..1, and usually a
 * `reset_time` timestamp. Buckets that have never been used report `remaining_fraction: 1` and
 * omit `reset_time`.
 *
 * The CLI may print glog lines before the JSON object; the parser skips that preamble. The
 * human-readable `response` table is ignored in favor of the structured groups.
 */
object AntigravityUsageParser {
    fun parse(body: String, nowMs: Long): ParsedUsage {
        val root = extractJson(body)
        val status = root.optStringOrNull("status")
        if (status == null || !status.equals("SUCCESS", ignoreCase = true)) {
            throw UsageParseException("Antigravity CLI did not report SUCCESS.")
        }
        val command = root.optJSONObject("command")
            ?: throw UsageParseException("Antigravity response was missing the command object.")
        if (command.optStringOrNull("name") != "usage") {
            throw UsageParseException("Antigravity response was not for the usage command.")
        }
        val data = command.optJSONObject("data")
            ?: throw UsageParseException("Antigravity response was missing usage data.")
        val groups = data.optJSONArray("groups")
            ?: throw UsageParseException("Antigravity response was missing quota groups.")

        val windows = LinkedHashMap<String, ParsedWindow>()
        var order = 0
        for (groupIndex in 0 until groups.length()) {
            val group = groups.optJSONObject(groupIndex) ?: continue
            val groupName = group.optStringOrNull("name") ?: continue
            val buckets = group.optJSONArray("buckets") ?: continue
            val groupWindows = mutableListOf<ParsedWindow>()
            for (bucketIndex in 0 until buckets.length()) {
                val bucket = buckets.optJSONObject(bucketIndex) ?: continue
                if (bucket.optBoolean("disabled", false)) continue
                val id = bucket.optStringOrNull("id") ?: continue
                if (id in windows || groupWindows.any { it.id == id }) continue
                val kind = parseWindowKind(bucket.optStringOrNull("window")) ?: continue
                val remaining = bucket.numberOrNull("remaining_fraction") ?: continue
                val fraction = remaining.coerceIn(0.0, 1.0)
                val usedPercent = ((1.0 - fraction) * 100.0).roundToInt().coerceIn(0, 100)
                val resetAtMs = bucket.optStringOrNull("reset_time")
                    ?.let(::parseTimestamp)
                    ?.takeIf { it > nowMs }
                val observation = WindowObservation(
                    usedPercent = usedPercent,
                    resetAtMs = resetAtMs,
                    // Keep tiny usage visible to the state machine even if the gauge rounds to 0%.
                    hasUsage = fraction < 1.0,
                    limitReached = fraction <= 0.0,
                )
                groupWindows += ParsedWindow(
                    id = id,
                    kind = kind,
                    observation = observation,
                    groupName = groupName,
                )
            }
            // Show the shorter window first (5-hour above weekly) within each model group,
            // regardless of the order in which the CLI returns its buckets.
            groupWindows.sortedBy { it.kind.ordinal }.forEach { window ->
                windows[window.id] = window.copy(order = order++)
            }
        }
        if (windows.isEmpty()) {
            throw UsageParseException("Antigravity CLI returned no usable quota windows.")
        }
        return ParsedUsage(
            planType = null,
            windows = windows,
            resetCredits = null,
            limitReached = windows.values.any { it.observation.limitReached },
        )
    }

    private fun extractJson(body: String): JSONObject {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) throw UsageParseException("Antigravity returned an empty response.")
        try {
            return JSONObject(trimmed)
        } catch (_: Exception) {
            // The Android CLI logs a line before the JSON object; recover the JSON payload.
        }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                return JSONObject(trimmed.substring(start, end + 1))
            } catch (_: Exception) {
                // Fall through to the shared error below.
            }
        }
        throw UsageParseException("Antigravity returned invalid JSON.")
    }

    private fun parseWindowKind(raw: String?): WindowKind? = when (raw?.trim()?.lowercase()) {
        "5h", "5-hour", "five_hour" -> WindowKind.FIVE_HOUR
        "weekly", "week", "7d" -> WindowKind.WEEKLY
        "monthly" -> WindowKind.MONTHLY
        else -> null
    }

    private fun parseTimestamp(value: String): Long? = try {
        OffsetDateTime.parse(value).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }
}
