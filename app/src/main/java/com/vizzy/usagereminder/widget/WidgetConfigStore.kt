package com.vizzy.usagereminder.widget

import android.content.Context
import androidx.core.content.edit
import com.vizzy.usagereminder.data.Provider

/**
 * Persists per-widget configuration. Every widget shares one provider; this is what lets a
 * single widget entry in the launcher picker cover any provider and limit combination.
 */
class WidgetConfigStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(appWidgetId: Int): WidgetConfig = WidgetConfig(
        provider = Provider.fromKey(prefs.getString(providerKey(appWidgetId), null)) ?: Provider.CODEX,
        window = WidgetWindow.fromKey(prefs.getString(windowKey(appWidgetId), null)),
        ringCenter = CompactRingCenter.fromKey(prefs.getString(centerKey(appWidgetId), null)),
    )

    fun save(appWidgetId: Int, config: WidgetConfig) {
        prefs.edit {
            putString(providerKey(appWidgetId), config.provider.key)
            putString(windowKey(appWidgetId), config.window.key)
            putString(centerKey(appWidgetId), config.ringCenter.key)
        }
    }

    fun delete(appWidgetId: Int) {
        prefs.edit {
            remove(providerKey(appWidgetId))
            remove(windowKey(appWidgetId))
            remove(centerKey(appWidgetId))
        }
    }

    private fun providerKey(appWidgetId: Int): String = "provider_$appWidgetId"

    private fun windowKey(appWidgetId: Int): String = "window_$appWidgetId"

    private fun centerKey(appWidgetId: Int): String = "ring_center_$appWidgetId"

    private companion object {
        const val PREFS_NAME = "widget_config"
    }
}
