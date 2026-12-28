package com.vizzy.usagereminder.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.widget.UsageWidgetProvider

/**
 * Re-schedules alarms after reboot, app update, or clock/timezone changes, refreshes widgets
 * (including on locale changes), and kicks off a refresh so stale state is corrected quickly.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in HANDLED_ACTIONS) return
        val appContext = context.applicationContext
        AppGraph.ensureInit(appContext)
        val graph = AppGraph
        graph.settingsStore.reload()
        UsageWidgetProvider.updateAll(appContext)
        if (graph.connectedAccounts().isEmpty()) return
        if (action == Intent.ACTION_LOCALE_CHANGED) return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // Replace any old constraints, including one-time chains from earlier versions.
            graph.syncScheduler.cancelAll()
            graph.syncScheduler.ensurePeriodicSync()
        }
        graph.usageRepository.rescheduleAlarms()
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED
        ) {
            graph.syncScheduler.enqueueImmediateSync()
        }
    }

    private companion object {
        val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}
