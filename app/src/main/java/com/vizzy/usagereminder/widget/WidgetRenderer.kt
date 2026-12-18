package com.vizzy.usagereminder.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.vizzy.usagereminder.MainActivity
import com.vizzy.usagereminder.R
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowState
import java.time.ZoneId
import java.util.Locale

/**
 * Input for a single widget render. [widthDp] and [heightDp] come from the launcher's
 * AppWidget options and decide whether the widget uses a wide card or a compact ring.
 */
internal data class WidgetRenderInput(
    val config: WidgetConfig,
    val widthDp: Int,
    val heightDp: Int,
    val signedIn: Boolean,
    val snapshot: UsageSnapshot,
    val inverseUsage: Boolean,
    val nowMs: Long,
) {
    fun window(kind: WindowKind): WindowState? = if (signedIn) snapshot.windows[kind] else null
}

/**
 * Builds RemoteViews for every widget variant. All layouts share the same palette and data
 * semantics as the in-app dashboard, including inverse mode (free instead of used).
 */
internal object WidgetRenderer {
    // Ring diameters in dp; these must match the FrameLayout sizes in the widget layouts.
    private const val RING_LANDSCAPE_SINGLE = 76
    private const val RING_LANDSCAPE_BOTH = 44
    private const val RING_SQUARE_SINGLE_SMALL = 64
    private const val RING_SQUARE_SINGLE = 82
    private const val RING_SQUARE_SINGLE_LARGE = 114
    private const val RING_SQUARE_BOTH_SMALL = 42
    private const val RING_SQUARE_BOTH = 58

    private const val DASH = "—"

    fun render(context: Context, input: WidgetRenderInput): RemoteViews {
        val layout = selectWidgetLayout(input.config, input.widthDp, input.heightDp)
        val palette = Palette(context)
        val locale = Locale.getDefault()
        val zone = ZoneId.systemDefault()
        val views = RemoteViews(context.packageName, layoutRes(layout))

        val description: String = when (layout) {
            WidgetLayoutKind.LANDSCAPE_SINGLE -> {
                val kind = input.config.window.singleKind ?: WindowKind.FIVE_HOUR
                val window = input.window(kind)
                bindLandscapeSingle(context, views, kind, window, input, palette, locale, zone)
                windowDescription(kind, window, input, locale, zone)
            }

            WidgetLayoutKind.LANDSCAPE_BOTH -> {
                val five = input.window(WindowKind.FIVE_HOUR)
                val weekly = input.window(WindowKind.WEEKLY)
                bindLandscapeBoth(context, views, input, palette, locale, zone)
                windowDescription(WindowKind.FIVE_HOUR, five, input, locale, zone) + " " +
                    windowDescription(WindowKind.WEEKLY, weekly, input, locale, zone)
            }

            WidgetLayoutKind.SQUARE_SINGLE_SMALL,
            WidgetLayoutKind.SQUARE_SINGLE,
            WidgetLayoutKind.SQUARE_SINGLE_LARGE,
            -> {
                val kind = input.config.window.singleKind ?: WindowKind.FIVE_HOUR
                val window = input.window(kind)
                bindSquareSingle(context, views, layout, kind, window, input, palette, locale, zone)
                windowDescription(kind, window, input, locale, zone)
            }

            WidgetLayoutKind.SQUARE_BOTH_SMALL,
            WidgetLayoutKind.SQUARE_BOTH,
            -> {
                val five = input.window(WindowKind.FIVE_HOUR)
                val weekly = input.window(WindowKind.WEEKLY)
                bindSquareBoth(context, views, layout, input, palette, locale, zone)
                windowDescription(WindowKind.FIVE_HOUR, five, input, locale, zone) + " " +
                    windowDescription(WindowKind.WEEKLY, weekly, input, locale, zone)
            }
        }

        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context))
        views.setContentDescription(R.id.widget_root, description)
        return views
    }

    // ---- Layout bindings -------------------------------------------------------------------

    private fun bindLandscapeSingle(
        context: Context,
        views: RemoteViews,
        kind: WindowKind,
        window: WindowState?,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val used = window?.usedPercent
        val resetAt = window?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null

        views.setImageViewBitmap(
            R.id.widget_ring,
            WidgetRingRenderer.render(context, RING_LANDSCAPE_SINGLE, shown),
        )
        views.setContentDescription(R.id.widget_ring, ringDescription(shown, used, input))
        views.setTextColor(R.id.widget_ring_percent, palette.primary)
        views.setTextViewText(R.id.widget_ring_percent, WidgetFormat.percentText(shown))

        views.setTextColor(R.id.widget_title, palette.accent)
        views.setTextViewText(R.id.widget_title, kind.widgetTitle())
        views.setTextColor(R.id.widget_time, palette.primary)
        views.setTextColor(R.id.widget_reset, palette.secondary)
        views.setTextColor(R.id.widget_status, palette.statusColor(used))

        when {
            !input.signedIn -> {
                views.setTextViewText(R.id.widget_time, DASH)
                views.setTextViewText(R.id.widget_reset, "Tap to sign in")
                views.setViewVisibility(R.id.widget_status, View.GONE)
            }

            window == null -> {
                views.setTextViewText(R.id.widget_time, DASH)
                views.setTextViewText(R.id.widget_reset, "No usage data yet")
                views.setViewVisibility(R.id.widget_status, View.GONE)
            }

            else -> {
                val time = if (resetAt != null && resetAt > input.nowMs) {
                    WidgetFormat.clockTime(resetAt, locale, zone)
                } else {
                    DASH
                }
                views.setTextViewText(R.id.widget_time, time)
                views.setTextViewText(R.id.widget_reset, WidgetFormat.resetLine(resetAt, input.nowMs, locale, zone))
                views.setViewVisibility(R.id.widget_status, View.VISIBLE)
                views.setTextViewText(R.id.widget_status, WidgetFormat.statusLabel(used))
            }
        }
    }

    private fun bindLandscapeBoth(
        context: Context,
        views: RemoteViews,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        bindCompactSide(
            context = context,
            views = views,
            ids = FIVE_SIDE,
            window = input.window(WindowKind.FIVE_HOUR),
            input = input,
            palette = palette,
            locale = locale,
            zone = zone,
            ringDp = RING_LANDSCAPE_BOTH,
            title = WindowKind.FIVE_HOUR.widgetShortTitle(),
        )
        bindCompactSide(
            context = context,
            views = views,
            ids = WEEKLY_SIDE,
            window = input.window(WindowKind.WEEKLY),
            input = input,
            palette = palette,
            locale = locale,
            zone = zone,
            ringDp = RING_LANDSCAPE_BOTH,
            title = WindowKind.WEEKLY.widgetShortTitle(),
        )
    }

    private fun bindSquareSingle(
        context: Context,
        views: RemoteViews,
        layout: WidgetLayoutKind,
        kind: WindowKind,
        window: WindowState?,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val used = window?.usedPercent
        val resetAt = window?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null

        views.setImageViewBitmap(
            R.id.widget_ring,
            WidgetRingRenderer.render(context, ringSizeDp(layout), shown),
        )
        views.setContentDescription(R.id.widget_ring, ringDescription(shown, used, input))
        views.setTextColor(R.id.widget_title, palette.accent)
        views.setTextViewText(R.id.widget_title, kind.widgetTitle())
        views.setTextColor(R.id.widget_ring_value, palette.primary)
        views.setTextColor(R.id.widget_footer, palette.secondary)

        when {
            !input.signedIn -> {
                views.setTextViewText(R.id.widget_ring_value, DASH)
                views.setTextViewText(R.id.widget_footer, "Sign in to track usage")
            }

            window == null -> {
                views.setTextViewText(R.id.widget_ring_value, DASH)
                views.setTextViewText(R.id.widget_footer, "No usage data yet")
            }

            input.config.ringCenter == CompactRingCenter.RESET_TIME -> {
                val value = if (resetAt != null && resetAt > input.nowMs) {
                    WidgetFormat.clockTime(resetAt, locale, zone)
                } else {
                    DASH
                }
                views.setTextViewText(R.id.widget_ring_value, value)
                views.setTextViewText(R.id.widget_footer, WidgetFormat.usageLine(used, input.inverseUsage))
            }

            else -> {
                // Ring center shows the usage percentage; the footer keeps the reset time.
                views.setTextViewText(R.id.widget_ring_value, WidgetFormat.percentText(shown))
                views.setTextViewText(R.id.widget_footer, WidgetFormat.resetFooterLine(resetAt, input.nowMs, locale, zone))
            }
        }
    }

    private fun bindSquareBoth(
        context: Context,
        views: RemoteViews,
        layout: WidgetLayoutKind,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val small = layout == WidgetLayoutKind.SQUARE_BOTH_SMALL
        val ringDp = ringSizeDp(layout)
        bindCompactSide(
            context = context,
            views = views,
            ids = FIVE_SIDE,
            window = input.window(WindowKind.FIVE_HOUR),
            input = input,
            palette = palette,
            locale = locale,
            zone = zone,
            ringDp = ringDp,
            title = if (small) WindowKind.FIVE_HOUR.widgetShortTitle() else WindowKind.FIVE_HOUR.widgetTitle(),
        )
        bindCompactSide(
            context = context,
            views = views,
            ids = WEEKLY_SIDE,
            window = input.window(WindowKind.WEEKLY),
            input = input,
            palette = palette,
            locale = locale,
            zone = zone,
            ringDp = ringDp,
            title = if (small) WindowKind.WEEKLY.widgetShortTitle() else WindowKind.WEEKLY.widgetTitle(),
        )
    }

    private fun bindCompactSide(
        context: Context,
        views: RemoteViews,
        ids: SideIds,
        window: WindowState?,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
        ringDp: Int,
        title: String,
    ) {
        val used = window?.usedPercent
        val resetAt = window?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null

        views.setImageViewBitmap(ids.ring, WidgetRingRenderer.render(context, ringDp, shown))
        views.setContentDescription(ids.ring, ringDescription(shown, used, input))
        views.setTextColor(ids.percent, palette.primary)
        views.setTextViewText(ids.percent, WidgetFormat.percentText(shown))
        views.setTextColor(ids.title, palette.accent)
        views.setTextViewText(ids.title, title)
        views.setTextColor(ids.time, palette.primary)
        val time = if (input.signedIn && window != null && resetAt != null && resetAt > input.nowMs) {
            WidgetFormat.clockTime(resetAt, locale, zone)
        } else {
            DASH
        }
        views.setTextViewText(ids.time, time)
        views.setTextColor(ids.reset, palette.secondary)
        val resetText = when {
            !input.signedIn -> "Sign in"
            window == null -> "No usage data"
            else -> WidgetFormat.resetLine(resetAt, input.nowMs, locale, zone)
        }
        views.setTextViewText(ids.reset, resetText)
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private fun layoutRes(layout: WidgetLayoutKind): Int = when (layout) {
        WidgetLayoutKind.LANDSCAPE_SINGLE -> R.layout.widget_landscape_single
        WidgetLayoutKind.LANDSCAPE_BOTH -> R.layout.widget_landscape_both
        WidgetLayoutKind.SQUARE_SINGLE_SMALL -> R.layout.widget_square_single_small
        WidgetLayoutKind.SQUARE_SINGLE -> R.layout.widget_square_single
        WidgetLayoutKind.SQUARE_SINGLE_LARGE -> R.layout.widget_square_single_large
        WidgetLayoutKind.SQUARE_BOTH_SMALL -> R.layout.widget_square_both_small
        WidgetLayoutKind.SQUARE_BOTH -> R.layout.widget_square_both
    }

    private fun ringSizeDp(layout: WidgetLayoutKind): Int = when (layout) {
        WidgetLayoutKind.LANDSCAPE_SINGLE -> RING_LANDSCAPE_SINGLE
        WidgetLayoutKind.LANDSCAPE_BOTH -> RING_LANDSCAPE_BOTH
        WidgetLayoutKind.SQUARE_SINGLE_SMALL -> RING_SQUARE_SINGLE_SMALL
        WidgetLayoutKind.SQUARE_SINGLE -> RING_SQUARE_SINGLE
        WidgetLayoutKind.SQUARE_SINGLE_LARGE -> RING_SQUARE_SINGLE_LARGE
        WidgetLayoutKind.SQUARE_BOTH_SMALL -> RING_SQUARE_BOTH_SMALL
        WidgetLayoutKind.SQUARE_BOTH -> RING_SQUARE_BOTH
    }

    private fun WindowKind.widgetTitle(): String = when (this) {
        WindowKind.FIVE_HOUR -> "5-hour limit"
        WindowKind.WEEKLY -> "Weekly limit"
    }

    private fun WindowKind.widgetShortTitle(): String = when (this) {
        WindowKind.FIVE_HOUR -> "5-hour"
        WindowKind.WEEKLY -> "Weekly"
    }

    private fun ringDescription(shown: Int?, used: Int?, input: WidgetRenderInput): String = when {
        !input.signedIn -> "Sign in"
        used == null || shown == null -> "No usage data"
        else -> "$shown% ${if (input.inverseUsage) "free" else "used"}"
    }

    private fun windowDescription(
        kind: WindowKind,
        window: WindowState?,
        input: WidgetRenderInput,
        locale: Locale,
        zone: ZoneId,
    ): String {
        val title = kind.title
        if (!input.signedIn) return "$title: sign in to track usage."
        if (window == null) return "$title: no usage data yet."
        val parts = mutableListOf<String>()
        parts += WidgetFormat.usageLine(window.usedPercent, input.inverseUsage)
        parts += WidgetFormat.resetDescription(window.resetAtMs, input.nowMs, locale, zone)
        if (window.usedPercent != null) parts += WidgetFormat.statusLabel(window.usedPercent)
        return "$title: ${parts.joinToString(". ")}."
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private data class SideIds(
        val ring: Int,
        val percent: Int,
        val title: Int,
        val time: Int,
        val reset: Int,
    )

    private val FIVE_SIDE = SideIds(
        ring = R.id.widget_five_ring,
        percent = R.id.widget_five_percent,
        title = R.id.widget_five_title,
        time = R.id.widget_five_time,
        reset = R.id.widget_five_reset,
    )

    private val WEEKLY_SIDE = SideIds(
        ring = R.id.widget_weekly_ring,
        percent = R.id.widget_weekly_percent,
        title = R.id.widget_weekly_title,
        time = R.id.widget_weekly_time,
        reset = R.id.widget_weekly_reset,
    )
}

private class Palette(context: Context) {
    val primary: Int = context.getColor(R.color.widget_text_primary)
    val secondary: Int = context.getColor(R.color.widget_text_secondary)
    val accent: Int = context.getColor(R.color.widget_accent)
    val success: Int = context.getColor(R.color.widget_success)
    val warning: Int = context.getColor(R.color.widget_warning)
    val danger: Int = context.getColor(R.color.widget_danger)

    fun statusColor(usedPercent: Int?): Int = when {
        usedPercent == null -> secondary
        usedPercent >= 100 -> danger
        usedPercent >= 80 -> warning
        else -> success
    }
}
