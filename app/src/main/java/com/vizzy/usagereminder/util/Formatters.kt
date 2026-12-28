package com.vizzy.usagereminder.util

import com.vizzy.usagereminder.data.MINUTES_PER_DAY
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

object Formatters {
    /** Wait until [formatCountdown] drops one displayed unit, or until the reset itself. */
    fun nextCountdownTickMs(remainingMs: Long): Long? {
        val unitMs = when {
            remainingMs <= 0 -> return null
            remainingMs < 1_000L -> return remainingMs
            remainingMs < 3_600_000L -> 1_000L
            remainingMs < 86_400_000L -> 60_000L
            else -> 3_600_000L
        }
        // The formatter rounds down, so an exact boundary still shows the higher value.
        return remainingMs % unitMs + 1L
    }

    fun formatCountdown(remainingMs: Long): String {
        val totalSeconds = max(0L, remainingMs) / 1000L
        val days = totalSeconds / 86_400
        val hours = (totalSeconds % 86_400) / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatAbsoluteTime(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val locale = Locale.getDefault()
        val target = Date(epochMs)
        val now = Date(nowMs)
        val sameDay = SimpleDateFormat("yyyyMMdd", locale).format(target) ==
            SimpleDateFormat("yyyyMMdd", locale).format(now)
        val pattern = if (sameDay) "h:mm a" else "EEE, MMM d 'at' h:mm a"
        return SimpleDateFormat(pattern, locale).format(target)
    }

    /** Formats a minute-of-day value (0..1439) as a 12-hour clock time, e.g. "10:00 PM". */
    fun formatClockTime(minuteOfDay: Int): String {
        val normalized = Math.floorMod(minuteOfDay, MINUTES_PER_DAY)
        val hour24 = normalized / 60
        val minute = normalized % 60
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val suffix = if (hour24 < 12) "AM" else "PM"
        return String.format(Locale.getDefault(), "%d:%02d %s", hour12, minute, suffix)
    }

    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffSeconds = max(0L, nowMs - timestampMs) / 1000L
        return when {
            diffSeconds < 10 -> "just now"
            diffSeconds < 60 -> "${diffSeconds}s ago"
            diffSeconds < 3600 -> "${diffSeconds / 60}m ago"
            diffSeconds < 86_400 -> "${diffSeconds / 3600}h ago"
            else -> "${diffSeconds / 86_400}d ago"
        }
    }

    fun formatPlan(planType: String?): String? = when (planType?.trim()?.lowercase()) {
        null, "" -> null
        "plus" -> "ChatGPT Plus"
        "pro" -> "ChatGPT Pro"
        "team" -> "ChatGPT Team"
        "business" -> "ChatGPT Business"
        "enterprise" -> "ChatGPT Enterprise"
        "edu" -> "ChatGPT Edu"
        "free" -> "ChatGPT Free"
        "opencode-go", "opencode_go" -> "OpenCode Go"
        else -> planType.trim().replaceFirstChar { it.uppercase() }
    }

    /** Masks an API key for display, keeping only the last four characters. */
    fun maskApiKey(apiKey: String): String {
        val trimmed = apiKey.trim()
        if (trimmed.length <= 4) return "••••"
        return "••••${trimmed.takeLast(4)}"
    }
}
