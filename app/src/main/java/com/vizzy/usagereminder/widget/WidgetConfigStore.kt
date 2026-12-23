package com.vizzy.usagereminder.widget

import android.content.Context
import androidx.core.content.edit
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.Provider

/**
 * Persists per-widget configuration. Every widget targets a connected account (or a provider
 * for legacy provider-only configs); this is what lets a single widget entry in the launcher
 * picker cover any account and limit combination.
 */
class WidgetConfigStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(appWidgetId: Int): WidgetConfig = WidgetConfig(
        accountId = prefs.getString(accountKey(appWidgetId), null)
            ?.takeIf { it.isNotBlank() }
            ?.let { AccountId(it) },
        provider = Provider.fromKey(prefs.getString(providerKey(appWidgetId), null)) ?: Provider.CODEX,
        window = WidgetWindow.fromKey(prefs.getString(windowKey(appWidgetId), null)),
        ringCenter = CompactRingCenter.fromKey(prefs.getString(centerKey(appWidgetId), null)),
        gaugeStyle = GaugeStyle.fromKey(prefs.getString(gaugeKey(appWidgetId), null)) ?: GaugeStyle.RING,
        windowIds = prefs.getString(windowIdsKey(appWidgetId), null)
            ?.takeIf { it.isNotBlank() }
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty(),
    )

    fun save(appWidgetId: Int, config: WidgetConfig) {
        prefs.edit {
            val accountId = config.accountId
            if (accountId != null) {
                putString(accountKey(appWidgetId), accountId.value)
            } else {
                remove(accountKey(appWidgetId))
            }
            putString(providerKey(appWidgetId), config.provider.key)
            putString(windowKey(appWidgetId), config.window.key)
            putString(centerKey(appWidgetId), config.ringCenter.key)
            putString(gaugeKey(appWidgetId), config.gaugeStyle.key)
            if (config.windowIds.isEmpty()) {
                remove(windowIdsKey(appWidgetId))
            } else {
                putString(windowIdsKey(appWidgetId), config.windowIds.joinToString("\n"))
            }
        }
    }

    fun delete(appWidgetId: Int) {
        prefs.edit {
            remove(accountKey(appWidgetId))
            remove(providerKey(appWidgetId))
            remove(windowKey(appWidgetId))
            remove(centerKey(appWidgetId))
            remove(gaugeKey(appWidgetId))
            remove(windowIdsKey(appWidgetId))
        }
    }

    private fun accountKey(appWidgetId: Int): String = "account_$appWidgetId"

    private fun providerKey(appWidgetId: Int): String = "provider_$appWidgetId"

    private fun windowKey(appWidgetId: Int): String = "window_$appWidgetId"

    private fun centerKey(appWidgetId: Int): String = "ring_center_$appWidgetId"

    private fun gaugeKey(appWidgetId: Int): String = "gauge_style_$appWidgetId"

    private fun windowIdsKey(appWidgetId: Int): String = "window_ids_$appWidgetId"

    private companion object {
        const val PREFS_NAME = "widget_config"
    }
}
