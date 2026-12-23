package com.vizzy.usagereminder.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.vizzy.usagereminder.MainActivity
import com.vizzy.usagereminder.R
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.data.windowCompactLabel
import com.vizzy.usagereminder.data.windowTitle
import java.time.ZoneId
import java.util.Locale

/**
 * Input for a single widget render. [widthDp] and [heightDp] come from the launcher's
 * AppWidget options and decide whether the widget uses a wide card or a compact ring.
 * [signedIn] is true when the configured provider is connected; [snapshot] is that provider's
 * stored usage snapshot.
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
    /** Resolves the configured windows to slot metadata plus live state. */
    fun selectedSlots(): List<WidgetWindowSlot> {
        val ids: List<String> = when {
            config.windowIds.isNotEmpty() -> config.windowIds
            config.window == WidgetWindow.ALL -> if (config.provider == Provider.ANTIGRAVITY) {
                snapshot.sortedWindows().map { it.id }
            } else {
                config.provider.windows.map { it.key }
            }
            else -> listOf(
                (config.window.singleKind ?: config.provider.windows.firstOrNull() ?: WindowKind.FIVE_HOUR).key,
            )
        }
        return ids.distinct().map { id ->
            val stored = snapshot.windows[id]
            WidgetWindowSlot(
                id = id,
                kind = stored?.kind ?: windowKindForId(id),
                groupName = stored?.groupName,
                state = if (signedIn) stored else null,
            )
        }
    }
}

/**
 * Builds RemoteViews for every widget variant. All layouts share the same palette and data
 * semantics as the in-app dashboard, including inverse mode (free instead of used).
 */
internal object WidgetRenderer {
    // Ring diameters in dp; these must match the FrameLayout sizes in the widget layouts.
    private const val RING_LANDSCAPE_SINGLE = 76
    private const val RING_LANDSCAPE_BOTH = 44
    private const val RING_LANDSCAPE_TRIPLE = 32
    private const val RING_SQUARE_SINGLE_SMALL = 64
    private const val RING_SQUARE_SINGLE = 82
    private const val RING_SQUARE_SINGLE_LARGE = 114
    private const val RING_SQUARE_BOTH_SMALL = 36
    private const val RING_SQUARE_BOTH = 52
    private const val RING_SQUARE_TRIPLE_SMALL = 25
    private const val RING_SQUARE_TRIPLE = 38

    private const val DASH = "—"

    fun render(context: Context, input: WidgetRenderInput): RemoteViews {
        val layout = selectWidgetLayout(input.config, input.widthDp, input.heightDp)
        val meter = input.config.gaugeStyle == GaugeStyle.METER
        val palette = Palette(context)
        val locale = Locale.getDefault()
        val zone = ZoneId.systemDefault()
        val provider = input.config.provider
        val views = RemoteViews(context.packageName, if (meter) meterLayoutRes(layout) else layoutRes(layout))
        val slots = input.selectedSlots()

        val description: String = when (layout) {
            WidgetLayoutKind.LANDSCAPE_SINGLE,
            WidgetLayoutKind.SQUARE_SINGLE_SMALL,
            WidgetLayoutKind.SQUARE_SINGLE,
            WidgetLayoutKind.SQUARE_SINGLE_LARGE,
            -> {
                val slot = slots.firstOrNull() ?: WidgetWindowSlot("", WindowKind.FIVE_HOUR)
                if (meter) {
                    bindMeterSingle(context, views, layout, provider, slot, input, palette, locale, zone)
                } else {
                    when (layout) {
                        WidgetLayoutKind.LANDSCAPE_SINGLE ->
                            bindLandscapeSingle(context, views, provider, slot, input, palette, locale, zone)
                        else ->
                            bindSquareSingle(context, views, layout, provider, slot, input, palette, locale, zone)
                    }
                }
                windowDescription(provider, slot, input, locale, zone)
            }

            WidgetLayoutKind.LANDSCAPE_BOTH,
            WidgetLayoutKind.LANDSCAPE_TRIPLE,
            WidgetLayoutKind.SQUARE_BOTH_SMALL,
            WidgetLayoutKind.SQUARE_BOTH,
            WidgetLayoutKind.SQUARE_TRIPLE_SMALL,
            WidgetLayoutKind.SQUARE_TRIPLE,
            -> {
                val triple = layout == WidgetLayoutKind.LANDSCAPE_TRIPLE ||
                    layout == WidgetLayoutKind.SQUARE_TRIPLE_SMALL ||
                    layout == WidgetLayoutKind.SQUARE_TRIPLE
                val sideSlots = if (triple) TRIPLE_SLOTS else BOTH_SLOTS
                val windowSlots = slots.take(sideSlots.size)
                if (meter) {
                    val compactTitles = layout == WidgetLayoutKind.LANDSCAPE_BOTH ||
                        layout == WidgetLayoutKind.LANDSCAPE_TRIPLE ||
                        layout == WidgetLayoutKind.SQUARE_BOTH_SMALL ||
                        layout == WidgetLayoutKind.SQUARE_TRIPLE_SMALL
                    bindMeterMulti(
                        context = context,
                        views = views,
                        slots = if (triple) METER_TRIPLE_SLOTS else METER_BOTH_SLOTS,
                        provider = provider,
                        windows = windowSlots,
                        input = input,
                        palette = palette,
                        locale = locale,
                        zone = zone,
                        compactTitles = compactTitles,
                    )
                } else {
                    when (layout) {
                        WidgetLayoutKind.LANDSCAPE_BOTH,
                        WidgetLayoutKind.LANDSCAPE_TRIPLE,
                        -> bindLandscapeMulti(context, views, sideSlots, provider, windowSlots, input, palette, locale, zone)

                        else -> bindSquareMulti(
                            context, views, layout, sideSlots, provider, windowSlots, input, palette, locale, zone,
                        )
                    }
                }
                windowSlots.joinToString(" ") { slot ->
                    windowDescription(provider, slot, input, locale, zone)
                }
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
        provider: Provider,
        slot: WidgetWindowSlot,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val used = slot.state?.usedPercent
        val resetAt = slot.state?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null

        views.setImageViewBitmap(
            R.id.widget_ring,
            WidgetRingRenderer.render(context, RING_LANDSCAPE_SINGLE, shown),
        )
        views.setContentDescription(R.id.widget_ring, ringDescription(shown, used, input))
        views.setTextColor(R.id.widget_ring_percent, palette.primary)
        views.setTextViewText(R.id.widget_ring_percent, WidgetFormat.percentText(shown))

        views.setTextColor(R.id.widget_title, palette.accent)
        views.setTextViewText(R.id.widget_title, WidgetFormat.singleTitle(provider, slot.kind, slot.groupName))
        views.setTextColor(R.id.widget_time, palette.primary)
        views.setTextColor(R.id.widget_reset, palette.secondary)
        views.setTextColor(R.id.widget_status, palette.statusColor(used, slot.state?.hitLimit == true))

        when {
            !input.signedIn -> {
                views.setTextViewText(R.id.widget_time, DASH)
                views.setTextViewText(R.id.widget_reset, "Tap to connect")
                views.setViewVisibility(R.id.widget_status, View.GONE)
            }

            slot.state == null -> {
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
                views.setTextViewText(
                    R.id.widget_status,
                    WidgetFormat.statusLabel(used, slot.state.hitLimit),
                )
            }
        }
    }

    private fun bindLandscapeMulti(
        context: Context,
        views: RemoteViews,
        slots: List<SideIds>,
        provider: Provider,
        windows: List<WidgetWindowSlot>,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        views.setTextViewText(R.id.widget_provider, provider.displayName)
        views.setTextColor(R.id.widget_provider, palette.secondary)
        val ringDp = if (slots.size >= 3) RING_LANDSCAPE_TRIPLE else RING_LANDSCAPE_BOTH
        windows.forEachIndexed { index, slot ->
            val side = slots.getOrNull(index) ?: return@forEachIndexed
            bindCompactSide(
                context = context,
                views = views,
                ids = side,
                window = slot.state,
                input = input,
                palette = palette,
                locale = locale,
                zone = zone,
                ringDp = ringDp,
                title = multiTitle(slot, compact = true),
            )
        }
    }

    private fun bindSquareSingle(
        context: Context,
        views: RemoteViews,
        layout: WidgetLayoutKind,
        provider: Provider,
        slot: WidgetWindowSlot,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val used = slot.state?.usedPercent
        val resetAt = slot.state?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null

        views.setImageViewBitmap(
            R.id.widget_ring,
            WidgetRingRenderer.render(context, ringSizeDp(layout), shown),
        )
        views.setContentDescription(R.id.widget_ring, ringDescription(shown, used, input))
        views.setTextColor(R.id.widget_title, palette.accent)
        views.setTextViewText(R.id.widget_title, WidgetFormat.singleTitle(provider, slot.kind, slot.groupName))
        views.setTextColor(R.id.widget_ring_value, palette.primary)
        views.setTextColor(R.id.widget_footer, palette.secondary)

        when {
            !input.signedIn -> {
                views.setTextViewText(R.id.widget_ring_value, DASH)
                views.setTextViewText(R.id.widget_footer, "Connect in app")
            }

            slot.state == null -> {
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

    private fun bindSquareMulti(
        context: Context,
        views: RemoteViews,
        layout: WidgetLayoutKind,
        slots: List<SideIds>,
        provider: Provider,
        windows: List<WidgetWindowSlot>,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val small = layout == WidgetLayoutKind.SQUARE_BOTH_SMALL ||
            layout == WidgetLayoutKind.SQUARE_TRIPLE_SMALL
        val ringDp = when (layout) {
            WidgetLayoutKind.SQUARE_BOTH -> RING_SQUARE_BOTH
            WidgetLayoutKind.SQUARE_BOTH_SMALL -> RING_SQUARE_BOTH_SMALL
            WidgetLayoutKind.SQUARE_TRIPLE -> RING_SQUARE_TRIPLE
            else -> RING_SQUARE_TRIPLE_SMALL
        }
        views.setTextViewText(R.id.widget_provider, provider.displayName)
        views.setTextColor(R.id.widget_provider, palette.secondary)
        windows.forEachIndexed { index, slot ->
            val side = slots.getOrNull(index) ?: return@forEachIndexed
            bindCompactSide(
                context = context,
                views = views,
                ids = side,
                window = slot.state,
                input = input,
                palette = palette,
                locale = locale,
                zone = zone,
                ringDp = ringDp,
                title = multiTitle(slot, compact = small),
            )
        }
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
            !input.signedIn -> "Connect"
            window == null -> "No usage data"
            else -> WidgetFormat.resetLine(resetAt, input.nowMs, locale, zone)
        }
        views.setTextViewText(ids.reset, resetText)
    }

    private fun bindMeterSingle(
        context: Context,
        views: RemoteViews,
        layout: WidgetLayoutKind,
        provider: Provider,
        slot: WidgetWindowSlot,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
    ) {
        val used = slot.state?.usedPercent
        val resetAt = slot.state?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null
        val valueText = if (input.signedIn && slot.state != null) {
            WidgetFormat.usageLine(used, input.inverseUsage)
        } else {
            DASH
        }

        views.setImageViewBitmap(R.id.widget_meter_bar, WidgetMeterRenderer.render(context, shown))
        views.setContentDescription(R.id.widget_meter_bar, ringDescription(shown, used, input))
        views.setTextColor(R.id.widget_title, palette.accent)
        views.setTextViewText(R.id.widget_title, WidgetFormat.singleTitle(provider, slot.kind, slot.groupName))
        views.setTextColor(R.id.widget_meter_value, palette.primary)
        views.setTextViewText(R.id.widget_meter_value, valueText)

        if (layout == WidgetLayoutKind.LANDSCAPE_SINGLE) {
            views.setTextColor(R.id.widget_time, palette.primary)
            views.setTextColor(R.id.widget_reset, palette.secondary)
            views.setTextColor(R.id.widget_status, palette.statusColor(used, slot.state?.hitLimit == true))
            when {
                !input.signedIn -> {
                    views.setTextViewText(R.id.widget_time, DASH)
                    views.setTextViewText(R.id.widget_reset, "Tap to connect")
                    views.setViewVisibility(R.id.widget_status, View.GONE)
                }

                slot.state == null -> {
                    views.setTextViewText(R.id.widget_time, DASH)
                    views.setTextViewText(R.id.widget_reset, "No usage data yet")
                    views.setViewVisibility(R.id.widget_status, View.GONE)
                }

                else -> {
                    views.setTextViewText(
                        R.id.widget_time,
                        if (resetAt != null && resetAt > input.nowMs) {
                            WidgetFormat.clockTime(resetAt, locale, zone)
                        } else {
                            DASH
                        },
                    )
                    views.setTextViewText(R.id.widget_reset, WidgetFormat.resetLine(resetAt, input.nowMs, locale, zone))
                    views.setViewVisibility(R.id.widget_status, View.VISIBLE)
                    views.setTextViewText(
                        R.id.widget_status,
                        WidgetFormat.statusLabel(used, slot.state.hitLimit),
                    )
                }
            }
        } else {
            views.setTextColor(R.id.widget_footer, palette.secondary)
            views.setTextViewText(
                R.id.widget_footer,
                when {
                    !input.signedIn -> "Connect in app"
                    slot.state == null -> "No usage data yet"
                    else -> WidgetFormat.resetFooterLine(resetAt, input.nowMs, locale, zone)
                },
            )
        }
    }

    private fun bindMeterMulti(
        context: Context,
        views: RemoteViews,
        slots: List<MeterSideIds>,
        provider: Provider,
        windows: List<WidgetWindowSlot>,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
        compactTitles: Boolean,
    ) {
        views.setTextViewText(R.id.widget_provider, provider.displayName)
        views.setTextColor(R.id.widget_provider, palette.secondary)
        windows.forEachIndexed { index, slot ->
            val side = slots.getOrNull(index) ?: return@forEachIndexed
            bindMeterSide(
                context = context,
                views = views,
                ids = side,
                window = slot.state,
                input = input,
                palette = palette,
                locale = locale,
                zone = zone,
                title = multiTitle(slot, compact = compactTitles),
            )
        }
    }

    private fun bindMeterSide(
        context: Context,
        views: RemoteViews,
        ids: MeterSideIds,
        window: WindowState?,
        input: WidgetRenderInput,
        palette: Palette,
        locale: Locale,
        zone: ZoneId,
        title: String,
    ) {
        val used = window?.usedPercent
        val resetAt = window?.resetAtMs
        val shown = if (input.signedIn) WidgetFormat.displayPercent(used, input.inverseUsage) else null

        views.setImageViewBitmap(ids.meter, WidgetMeterRenderer.render(context, shown))
        views.setContentDescription(ids.meter, ringDescription(shown, used, input))
        views.setTextColor(ids.percent, palette.primary)
        views.setTextViewText(ids.percent, WidgetFormat.percentText(shown))
        views.setTextColor(ids.title, palette.accent)
        views.setTextViewText(ids.title, title)
        views.setTextColor(ids.time, palette.primary)
        views.setTextViewText(
            ids.time,
            if (input.signedIn && window != null && resetAt != null && resetAt > input.nowMs) {
                WidgetFormat.clockTime(resetAt, locale, zone)
            } else {
                DASH
            },
        )
        views.setTextColor(ids.reset, palette.secondary)
        views.setTextViewText(
            ids.reset,
            when {
                !input.signedIn -> "Connect"
                window == null -> "No usage data"
                else -> WidgetFormat.resetLine(resetAt, input.nowMs, locale, zone)
            },
        )
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private fun multiTitle(slot: WidgetWindowSlot, compact: Boolean): String = when {
        !slot.groupName.isNullOrBlank() -> windowCompactLabel(slot.kind, slot.groupName)
        compact -> slot.kind.shortLabel
        else -> slot.kind.title
    }

    private fun layoutRes(layout: WidgetLayoutKind): Int = when (layout) {
        WidgetLayoutKind.LANDSCAPE_SINGLE -> R.layout.widget_landscape_single
        WidgetLayoutKind.LANDSCAPE_BOTH -> R.layout.widget_landscape_both
        WidgetLayoutKind.LANDSCAPE_TRIPLE -> R.layout.widget_landscape_triple
        WidgetLayoutKind.SQUARE_SINGLE_SMALL -> R.layout.widget_square_single_small
        WidgetLayoutKind.SQUARE_SINGLE -> R.layout.widget_square_single
        WidgetLayoutKind.SQUARE_SINGLE_LARGE -> R.layout.widget_square_single_large
        WidgetLayoutKind.SQUARE_BOTH_SMALL -> R.layout.widget_square_both_small
        WidgetLayoutKind.SQUARE_BOTH -> R.layout.widget_square_both
        WidgetLayoutKind.SQUARE_TRIPLE_SMALL -> R.layout.widget_square_triple_small
        WidgetLayoutKind.SQUARE_TRIPLE -> R.layout.widget_square_triple
    }

    private fun meterLayoutRes(layout: WidgetLayoutKind): Int = when (layout) {
        WidgetLayoutKind.LANDSCAPE_SINGLE -> R.layout.widget_meter_landscape_single
        WidgetLayoutKind.LANDSCAPE_BOTH -> R.layout.widget_meter_landscape_both
        WidgetLayoutKind.LANDSCAPE_TRIPLE -> R.layout.widget_meter_landscape_triple
        WidgetLayoutKind.SQUARE_SINGLE_SMALL -> R.layout.widget_meter_square_single_small
        WidgetLayoutKind.SQUARE_SINGLE -> R.layout.widget_meter_square_single
        WidgetLayoutKind.SQUARE_SINGLE_LARGE -> R.layout.widget_meter_square_single_large
        WidgetLayoutKind.SQUARE_BOTH_SMALL -> R.layout.widget_meter_square_both_small
        WidgetLayoutKind.SQUARE_BOTH -> R.layout.widget_meter_square_both
        WidgetLayoutKind.SQUARE_TRIPLE_SMALL -> R.layout.widget_meter_square_triple_small
        WidgetLayoutKind.SQUARE_TRIPLE -> R.layout.widget_meter_square_triple
    }

    private fun ringSizeDp(layout: WidgetLayoutKind): Int = when (layout) {
        WidgetLayoutKind.SQUARE_SINGLE_SMALL -> RING_SQUARE_SINGLE_SMALL
        WidgetLayoutKind.SQUARE_SINGLE -> RING_SQUARE_SINGLE
        WidgetLayoutKind.SQUARE_SINGLE_LARGE -> RING_SQUARE_SINGLE_LARGE
        else -> RING_SQUARE_SINGLE
    }

    private fun ringDescription(shown: Int?, used: Int?, input: WidgetRenderInput): String = when {
        !input.signedIn -> "Connect"
        used == null || shown == null -> "No usage data"
        else -> "$shown% ${if (input.inverseUsage) "free" else "used"}"
    }

    private fun windowDescription(
        provider: Provider,
        slot: WidgetWindowSlot,
        input: WidgetRenderInput,
        locale: Locale,
        zone: ZoneId,
    ): String {
        val title = "${provider.displayName} ${windowTitle(slot.kind, slot.groupName)}"
        val window = slot.state
        if (!input.signedIn) return "$title: connect to track usage."
        if (window == null) return "$title: no usage data yet."
        val parts = mutableListOf<String>()
        parts += WidgetFormat.usageLine(window.usedPercent, input.inverseUsage)
        parts += WidgetFormat.resetDescription(window.resetAtMs, input.nowMs, locale, zone)
        if (window.usedPercent != null) parts += WidgetFormat.statusLabel(window.usedPercent, window.hitLimit)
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

    private val MONTHLY_SIDE = SideIds(
        ring = R.id.widget_monthly_ring,
        percent = R.id.widget_monthly_percent,
        title = R.id.widget_monthly_title,
        time = R.id.widget_monthly_time,
        reset = R.id.widget_monthly_reset,
    )

    private val BOTH_SLOTS = listOf(FIVE_SIDE, WEEKLY_SIDE)
    private val TRIPLE_SLOTS = listOf(FIVE_SIDE, WEEKLY_SIDE, MONTHLY_SIDE)

    private data class MeterSideIds(
        val meter: Int,
        val percent: Int,
        val title: Int,
        val time: Int,
        val reset: Int,
    )

    private val METER_FIVE_SIDE = MeterSideIds(
        meter = R.id.widget_five_meter,
        percent = R.id.widget_five_percent,
        title = R.id.widget_five_title,
        time = R.id.widget_five_time,
        reset = R.id.widget_five_reset,
    )

    private val METER_WEEKLY_SIDE = MeterSideIds(
        meter = R.id.widget_weekly_meter,
        percent = R.id.widget_weekly_percent,
        title = R.id.widget_weekly_title,
        time = R.id.widget_weekly_time,
        reset = R.id.widget_weekly_reset,
    )

    private val METER_MONTHLY_SIDE = MeterSideIds(
        meter = R.id.widget_monthly_meter,
        percent = R.id.widget_monthly_percent,
        title = R.id.widget_monthly_title,
        time = R.id.widget_monthly_time,
        reset = R.id.widget_monthly_reset,
    )

    private val METER_BOTH_SLOTS = listOf(METER_FIVE_SIDE, METER_WEEKLY_SIDE)
    private val METER_TRIPLE_SLOTS = listOf(METER_FIVE_SIDE, METER_WEEKLY_SIDE, METER_MONTHLY_SIDE)
}

private class Palette(context: Context) {
    val primary: Int = context.getColor(R.color.widget_text_primary)
    val secondary: Int = context.getColor(R.color.widget_text_secondary)
    val accent: Int = context.getColor(R.color.widget_accent)
    val success: Int = context.getColor(R.color.widget_success)
    val warning: Int = context.getColor(R.color.widget_warning)
    val danger: Int = context.getColor(R.color.widget_danger)

    fun statusColor(usedPercent: Int?, hitLimit: Boolean = false): Int = when {
        usedPercent == null -> secondary
        hitLimit || usedPercent >= 100 -> danger
        usedPercent >= 80 -> warning
        else -> success
    }
}
