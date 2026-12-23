package com.vizzy.usagereminder.widget

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.data.windowCompactLabel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class WidgetWindow(val key: String) {
    FIVE_HOUR("five_hour"),
    WEEKLY("weekly"),
    MONTHLY("monthly"),
    ALL("all");

    val singleKind: WindowKind?
        get() = when (this) {
            FIVE_HOUR -> WindowKind.FIVE_HOUR
            WEEKLY -> WindowKind.WEEKLY
            MONTHLY -> WindowKind.MONTHLY
            ALL -> null
        }

    companion object {
        fun fromKey(key: String?): WidgetWindow = when (key) {
            // "both" is the pre-multi-provider key for the two-window layout; treat it as all.
            "both", "all" -> ALL
            "weekly" -> WEEKLY
            "monthly" -> MONTHLY
            "five_hour" -> FIVE_HOUR
            else -> FIVE_HOUR
        }
    }
}

enum class CompactRingCenter(val key: String) {
    RESET_TIME("reset_time"),
    PERCENT("percent");

    companion object {
        fun fromKey(key: String?): CompactRingCenter = entries.firstOrNull { it.key == key } ?: RESET_TIME
    }
}

data class WidgetConfig(
    /** Null only for widgets created before multi-account support (provider-level config). */
    val accountId: AccountId? = null,
    val provider: Provider = Provider.CODEX,
    val window: WidgetWindow = WidgetWindow.FIVE_HOUR,
    val ringCenter: CompactRingCenter = CompactRingCenter.RESET_TIME,
    val gaugeStyle: GaugeStyle = GaugeStyle.RING,
    /**
     * Explicit bucket ids for providers with dynamic windows (Google Antigravity). Empty for
     * legacy fixed-window providers, where [window] selects the content instead.
     */
    val windowIds: List<String> = emptyList(),
)

/** One configured widget window slot, with metadata recovered from the stored snapshot. */
data class WidgetWindowSlot(
    val id: String,
    val kind: WindowKind,
    val groupName: String? = null,
    val state: WindowState? = null,
)

fun windowKindForId(id: String): WindowKind =
    WindowKind.fromKey(id) ?: when {
        id.contains("weekly", ignoreCase = true) -> WindowKind.WEEKLY
        id.contains("monthly", ignoreCase = true) -> WindowKind.MONTHLY
        else -> WindowKind.FIVE_HOUR
    }

/**
 * Resolves which connected account a widget should display. Explicit account ids never fall
 * back to another account. Legacy provider-only configs prefer the migrated account id for that
 * provider, then the first connected account of the same provider.
 */
fun resolveWidgetAccount(config: WidgetConfig, accounts: List<AccountRef>): AccountRef? {
    val configured = config.accountId
    if (configured != null) return accounts.firstOrNull { it.id == configured }
    val legacyId = AccountId.legacy(config.provider)
    return accounts.firstOrNull { it.id == legacyId }
        ?: accounts.firstOrNull { it.provider == config.provider }
}

enum class WidgetLayoutKind {
    LANDSCAPE_SINGLE,
    LANDSCAPE_BOTH,
    LANDSCAPE_TRIPLE,
    SQUARE_SINGLE_SMALL,
    SQUARE_SINGLE,
    SQUARE_SINGLE_LARGE,
    SQUARE_BOTH_SMALL,
    SQUARE_BOTH,
    SQUARE_TRIPLE_SMALL,
    SQUARE_TRIPLE,
}

/**
 * Picks a widget layout from its configured content and its current bounds (in dp as reported
 * by the launcher). Wide bounds use the horizontal card; compact bounds use the ring.
 */
fun selectWidgetLayout(config: WidgetConfig, widthDp: Int, heightDp: Int): WidgetLayoutKind {
    val width = widthDp.coerceAtLeast(1)
    val height = heightDp.coerceAtLeast(1)
    val wide = width >= LANDSCAPE_MIN_WIDTH_DP && width >= height * LANDSCAPE_MIN_ASPECT_RATIO
    val selectionCount = when {
        config.windowIds.isNotEmpty() -> config.windowIds.size
        config.window == WidgetWindow.ALL ->
            if (config.provider == Provider.ANTIGRAVITY) 1 else config.provider.windows.size
        else -> 1
    }
    val multi = selectionCount > 1
    val triple = selectionCount >= 3
    if (wide) {
        return when {
            !multi -> WidgetLayoutKind.LANDSCAPE_SINGLE
            triple -> WidgetLayoutKind.LANDSCAPE_TRIPLE
            else -> WidgetLayoutKind.LANDSCAPE_BOTH
        }
    }
    val minDim = minOf(width, height)
    if (multi) {
        return when {
            triple -> if (minDim >= SQUARE_TRIPLE_REGULAR_MIN_DP) {
                WidgetLayoutKind.SQUARE_TRIPLE
            } else {
                WidgetLayoutKind.SQUARE_TRIPLE_SMALL
            }
            minDim >= SQUARE_BOTH_REGULAR_MIN_DP -> WidgetLayoutKind.SQUARE_BOTH
            else -> WidgetLayoutKind.SQUARE_BOTH_SMALL
        }
    }
    return when {
        minDim >= SQUARE_SINGLE_LARGE_MIN_DP -> WidgetLayoutKind.SQUARE_SINGLE_LARGE
        minDim >= SQUARE_SINGLE_REGULAR_MIN_DP -> WidgetLayoutKind.SQUARE_SINGLE
        else -> WidgetLayoutKind.SQUARE_SINGLE_SMALL
    }
}

private const val LANDSCAPE_MIN_WIDTH_DP = 230
private const val LANDSCAPE_MIN_ASPECT_RATIO = 1.3f
private const val SQUARE_SINGLE_REGULAR_MIN_DP = 140
private const val SQUARE_SINGLE_LARGE_MIN_DP = 200
private const val SQUARE_BOTH_REGULAR_MIN_DP = 160
private const val SQUARE_TRIPLE_REGULAR_MIN_DP = 160

/**
 * Pure-JVM formatting helpers used by the widgets. Kept free of Android imports so they can be
 * unit tested directly.
 */
object WidgetFormat {
    private const val TODAY = "today"
    private const val EM_DASH = "—"
    private const val ELLIPSIS = "…"

    fun displayPercent(usedPercent: Int?, inverseUsage: Boolean): Int? =
        usedPercent?.let { used ->
            val clamped = used.coerceIn(0, 100)
            if (inverseUsage) 100 - clamped else clamped
        }

    fun percentText(shownPercent: Int?): String = shownPercent?.let { "$it%" } ?: EM_DASH

    fun usageLine(usedPercent: Int?, inverseUsage: Boolean): String {
        val shown = displayPercent(usedPercent, inverseUsage) ?: return "No usage data"
        return "$shown% ${if (inverseUsage) "free" else "used"}"
    }

    fun statusLabel(usedPercent: Int?, hitLimit: Boolean = false): String = when {
        usedPercent == null -> "No data"
        hitLimit || usedPercent >= 100 -> "Limit reached"
        usedPercent >= 80 -> "Near limit"
        else -> "Available"
    }

    /** Title for a single-window widget, e.g. "Codex 5-hour" or "OpenCode Go Monthly". */
    fun singleTitle(provider: Provider, kind: WindowKind, groupName: String? = null): String {
        val label = if (groupName.isNullOrBlank()) kind.shortLabel else windowCompactLabel(kind, groupName)
        return "${provider.shortName} $label"
    }

    /**
     * Clock time with a non-breaking space before AM/PM so widget rings and cards never wrap
     * the suffix onto a second line.
     */
    fun clockTime(
        epochMs: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = DateTimeFormatter.ofPattern("h:mm\u00A0a", locale)
        .format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /**
     * Short day hint for a reset: "today", a weekday ("Tue") when the reset is within the next
     * six days, or a month/day ("Dec 25") further out.
     */
    fun resetDaySuffix(
        epochMs: Long,
        nowMs: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val target = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, target)
        return when {
            days <= 0L -> TODAY
            days <= 6L -> DateTimeFormatter.ofPattern("EEE", locale).format(target)
            else -> DateTimeFormatter.ofPattern("MMM d", locale).format(target)
        }
    }

    /** Secondary line under the large reset clock, e.g. "Resets today" or "Resets Tue". */
    fun resetLine(
        resetAtMs: Long?,
        nowMs: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = when {
        resetAtMs == null -> "No reset time"
        resetAtMs <= nowMs -> "Resetting$ELLIPSIS"
        else -> "Resets ${resetDaySuffix(resetAtMs, nowMs, locale, zone)}"
    }

    /** Footer line when the compact ring center is showing usage percent. */
    fun resetFooterLine(
        resetAtMs: Long?,
        nowMs: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (resetAtMs == null) return "No reset time"
        if (resetAtMs <= nowMs) return "Resetting$ELLIPSIS"
        val suffix = resetDaySuffix(resetAtMs, nowMs, locale, zone)
        val clock = clockTime(resetAtMs, locale, zone)
        return if (suffix == TODAY) "Resets $clock" else "Resets $suffix $clock"
    }

    fun resetDescription(
        resetAtMs: Long?,
        nowMs: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (resetAtMs == null) return "No reset time"
        if (resetAtMs <= nowMs) return "Resetting now"
        val suffix = resetDaySuffix(resetAtMs, nowMs, locale, zone)
        val clock = clockTime(resetAtMs, locale, zone)
        return if (suffix == TODAY) "Resets today at $clock" else "Resets $suffix at $clock"
    }
}
