package com.vizzy.usagereminder.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.ResetEvent
import com.vizzy.usagereminder.data.UsageStateMachine
import com.vizzy.usagereminder.data.WindowKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ResetAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESET_ALARM) return
        val provider = Provider.fromKey(intent.getStringExtra(EXTRA_PROVIDER)) ?: return
        val kind = WindowKind.fromKey(intent.getStringExtra(EXTRA_KIND)) ?: return
        if (kind !in provider.windows) return
        val trigger = Trigger.fromKey(intent.getStringExtra(EXTRA_TRIGGER)) ?: return
        val resetAtMs = intent.getLongExtra(EXTRA_RESET_AT, 0L)
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppGraph.ensureInit(appContext)
                handle(provider, kind, trigger, resetAtMs)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handle(provider: Provider, kind: WindowKind, trigger: Trigger, resetAtMs: Long) {
        val graph = AppGraph
        val now = System.currentTimeMillis()
        if (trigger == Trigger.PRECHECK) {
            // Refresh usage shortly before the reset so hitLimit reflects the ending window.
            graph.syncScheduler.enqueueImmediateSync()
            return
        }

        val state = graph.usageStore.load(provider).windows[kind] ?: return
        if (state.resetAtMs != resetAtMs) return // stale alarm from an older window
        if (state.notifiedResetAtMs == resetAtMs) return // a sync already handled this reset
        if (now < resetAtMs - EARLY_TOLERANCE_MS) {
            // Inexact alarm fired early: try again at the actual reset time.
            graph.alarmScheduler.scheduleSingleReset(provider, kind, resetAtMs)
            return
        }

        val settings = graph.settingsStore.settings.value
        if (!settings.isReminderEnabled(provider, kind)) return

        val event = ResetEvent(
            kind = kind,
            resetAtMs = resetAtMs,
            usedPercentBefore = state.usedPercent,
            hitLimitBefore = state.hitLimit,
        )
        val shouldNotify = UsageStateMachine.shouldNotify(event, settings.onlyWhenLimitHit) &&
            !graph.appInForeground

        // Mark as notified before posting so a concurrent sync cannot send a duplicate alert.
        graph.usageStore.update(provider) { snapshot ->
            val windows = snapshot.windows.toMutableMap()
            val current = windows[kind] ?: state
            windows[kind] = current.copy(
                notifiedResetAtMs = resetAtMs,
                hitLimit = if (shouldNotify) current.hitLimit else false,
            )
            snapshot.copy(windows = windows)
        }
        if (shouldNotify) {
            graph.notifier.notifyReset(provider, kind)
        }
        graph.usageRepository.reloadSnapshot()
        graph.syncScheduler.enqueueImmediateSync()
    }
}
