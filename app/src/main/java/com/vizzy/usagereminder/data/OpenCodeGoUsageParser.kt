package com.vizzy.usagereminder.data

import org.json.JSONObject
import java.time.OffsetDateTime
import kotlin.math.roundToInt

/**
 * Parser for the OpenCode Go usage endpoint (`GET /zen/go/v1/usage`).
 *
 * The response contains three windows under `usage`:
 * `rolling` (5-hour), `weekly`, and `monthly`. Each window is expected to carry a numeric
 * `percent` in 0..100, a `status` of `ok` or `rate-limited`, and an ISO-8601 `resetsAt`.
 * Decoding is all-or-nothing: any missing or malformed window fails the whole payload so a
 * partial report never overwrites the last good snapshot. Pure JVM so it can be unit tested.
 */
object OpenCodeGoUsageParser {
    private val WINDOW_FIELDS = listOf(
        "rolling" to WindowKind.FIVE_HOUR,
        "weekly" to WindowKind.WEEKLY,
        "monthly" to WindowKind.MONTHLY,
    )

    fun parse(body: String, nowMs: Long): ParsedUsage {
        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw UsageParseException("OpenCode Go returned invalid JSON.")
        }
        return parse(root, nowMs)
    }

    fun parse(root: JSONObject, nowMs: Long): ParsedUsage {
        val usage = root.optJSONObject("usage")
            ?: throw UsageParseException("OpenCode Go response was missing the usage object.")
        val windows = LinkedHashMap<WindowKind, WindowObservation>()
        for ((field, kind) in WINDOW_FIELDS) {
            val payload = usage.optJSONObject(field)
                ?: throw UsageParseException("OpenCode Go response was missing the $field window.")
            windows[kind] = parseWindow(field, payload, nowMs)
        }
        return ParsedUsage(
            planType = "opencode-go",
            windows = windows.entries.associate { (kind, observation) ->
                kind.key to ParsedWindow(id = kind.key, kind = kind, observation = observation)
            },
            resetCredits = null,
            limitReached = windows.values.any { it.limitReached },
        )
    }

    private fun parseWindow(field: String, payload: JSONObject, nowMs: Long): WindowObservation {
        val rawPercent = payload.opt("percent")
        val percent = (rawPercent as? Number)?.toDouble()?.takeIf { it.isFinite() }
            ?: throw UsageParseException("OpenCode Go $field window had an invalid percent.")
        if (percent < 0.0 || percent > 100.0) {
            throw UsageParseException("OpenCode Go $field window percent was out of range.")
        }
        val status = payload.optStringOrNull("status")
        if (status != "ok" && status != "rate-limited") {
            throw UsageParseException("OpenCode Go $field window had an invalid status.")
        }
        val resetsRaw = payload.optStringOrNull("resetsAt")
            ?: throw UsageParseException("OpenCode Go $field window was missing resetsAt.")
        val resetsAtMs = parseIsoTimestamp(resetsRaw)
            ?: throw UsageParseException("OpenCode Go $field window had an invalid resetsAt.")
        val rateLimited = status == "rate-limited"
        return WindowObservation(
            usedPercent = percent.roundToInt().coerceIn(0, 100),
            // Match the Codex parser: past reset timestamps are dropped; the state machine
            // still sees the previous cycle as completed when the window disappeared.
            resetAtMs = resetsAtMs.takeIf { it > nowMs },
            hasUsage = percent > 0.0 || rateLimited,
            limitReached = rateLimited || percent >= 100.0,
        )
    }

    private fun parseIsoTimestamp(value: String): Long? = try {
        OffsetDateTime.parse(value).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }
}
