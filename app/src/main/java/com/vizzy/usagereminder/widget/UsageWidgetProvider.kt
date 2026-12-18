package com.vizzy.usagereminder.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.accountIdentifier

/**
 * Single configurable home-screen widget provider. The per-widget [WidgetConfig] chooses the
 * account and limit(s) shown, and the launcher-reported bounds choose the layout: wide bounds
 * show a horizontal card, compact bounds show the rings.
 */
class UsageWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        AppGraph.ensureInit(context.applicationContext)
        for (appWidgetId in appWidgetIds) {
            renderWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        AppGraph.ensureInit(context.applicationContext)
        renderWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val store = WidgetConfigStore(context)
        for (appWidgetId in appWidgetIds) {
            store.delete(appWidgetId)
        }
    }

    companion object {
        private const val DEFAULT_WIDTH_DP = 250
        private const val DEFAULT_HEIGHT_DP = 110

        /** Re-renders every widget instance. No-op when no widgets are placed. */
        fun updateAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(appContext, UsageWidgetProvider::class.java))
            if (ids.isEmpty()) return
            AppGraph.ensureInit(appContext)
            for (appWidgetId in ids) {
                renderWidget(appContext, manager, appWidgetId)
            }
        }

        /** Re-renders one widget instance, e.g. after its configuration is saved. */
        fun updateWidget(context: Context, appWidgetId: Int) {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            AppGraph.ensureInit(appContext)
            renderWidget(appContext, manager, appWidgetId)
        }

        private fun renderWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            options: Bundle? = null,
        ) {
            val storedOptions = runCatching { manager.getAppWidgetOptions(appWidgetId) }.getOrNull()
            val widthDp = resolveDp(
                options,
                storedOptions,
                AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
                DEFAULT_WIDTH_DP,
            )
            val heightDp = resolveDp(
                options,
                storedOptions,
                AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
                DEFAULT_HEIGHT_DP,
            )
            val graph = AppGraph
            val config = WidgetConfigStore(context).load(appWidgetId)
            val resolved = resolveWidgetAccount(config, graph.connectedAccounts())
            val credential = resolved?.let { graph.credentialFor(it.id) }
            val connected = credential != null
            val accountId = resolved?.id
            val snapshot = if (connected && accountId != null) graph.usageStore.load(accountId) else UsageSnapshot()
            val effectiveConfig = if (resolved != null) config.copy(provider = resolved.provider) else config
            val accountLabel = if (credential != null) credential.accountIdentifier(snapshot) else null
            val remoteViews = WidgetRenderer.render(
                context = context,
                input = WidgetRenderInput(
                    config = effectiveConfig,
                    widthDp = widthDp,
                    heightDp = heightDp,
                    signedIn = connected,
                    snapshot = snapshot,
                    inverseUsage = graph.settingsStore.settings.value.inverseUsage,
                    nowMs = System.currentTimeMillis(),
                    accountLabel = accountLabel,
                ),
            )
            try {
                manager.updateAppWidget(appWidgetId, remoteViews)
            } catch (_: Exception) {
                // The widget may have been removed between querying options and updating.
            }
        }

        private fun resolveDp(
            primary: Bundle?,
            fallback: Bundle?,
            minKey: String,
            maxKey: String,
            default: Int,
        ): Int {
            val fromPrimary = primary?.getInt(minKey, 0) ?: 0
            if (fromPrimary > 0) return fromPrimary
            val fromFallback = fallback?.getInt(minKey, 0) ?: 0
            if (fromFallback > 0) return fromFallback
            // Some launchers only report the larger bound.
            val fromMax = fallback?.getInt(maxKey, 0) ?: 0
            return if (fromMax > 0) fromMax else default
        }
    }
}
