package com.vizzy.usagereminder.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.ResetEvent
import com.vizzy.usagereminder.data.UsageStateMachine
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.accountIdentifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ResetAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESET_ALARM) return
        val provider = Provider.fromKey(intent.getStringExtra(EXTRA_PROVIDER)) ?: return
        val accountId = intent.getStringExtra(EXTRA_ACCOUNT_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { AccountId(it) }
            ?: AccountId.legacy(provider)
        val windowId = intent.getStringExtra(EXTRA_WINDOW_ID)
            ?.takeIf { it.isNotBlank() }
            ?: WindowKind.fromKey(intent.getStringExtra(EXTRA_KIND))?.key
            ?: return
        val trigger = Trigger.fromKey(intent.getStringExtra(EXTRA_TRIGGER)) ?: return
        val resetAtMs = intent.getLongExtra(EXTRA_RESET_AT, 0L)
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppGraph.ensureInit(appContext)
                handle(accountId, provider, windowId, trigger, resetAtMs)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handle(
        accountId: AccountId,
        provider: Provider,
        windowId: String,
        trigger: Trigger,
        resetAtMs: Long,
    ) {
        val graph = AppGraph
        val now = System.currentTimeMillis()
        val state = graph.usageStore.load(accountId).windows[windowId] ?: return
        if (state.resetAtMs != resetAtMs) return // stale alarm from an older window
        if (state.notifiedResetAtMs == resetAtMs) return // a sync already handled this reset
        val settings = graph.settingsStore.settings.value
        if (!settings.isReminderEnabled(accountId, windowId)) return
        if (trigger == Trigger.PRECHECK) {
            if (now < resetAtMs && settings.onlyWhenLimitHit && state.needsLimitCheck() &&
                graph.usageNetwork.blockReason() == null
            ) {
                graph.syncScheduler.enqueueImmediateSync(accountId)
            }
            return
        }
        if (now < resetAtMs - EARLY_TOLERANCE_MS) {
            // Inexact alarm fired early: try again at the actual reset time.
            graph.alarmScheduler.scheduleSingleReset(accountId, provider, windowId, state.kind, resetAtMs)
            return
        }

        val event = ResetEvent(
            kind = state.kind,
            resetAtMs = resetAtMs,
            usedPercentBefore = state.usedPercent,
            hitLimitBefore = state.hitLimit,
            windowId = windowId,
            groupName = state.groupName,
        )
        val shouldNotify = UsageStateMachine.shouldNotify(event, settings.onlyWhenLimitHit) &&
            !graph.appInForeground &&
            !settings.isNotificationMutedAt(now)

        // Mark as notified before posting so a concurrent sync cannot send a duplicate alert.
        val updated = graph.usageStore.update(accountId) { snapshot ->
            val windows = snapshot.windows.toMutableMap()
            val current = windows[windowId] ?: state
            windows[windowId] = current.copy(
                notifiedResetAtMs = resetAtMs,
                hitLimit = if (shouldNotify) current.hitLimit else false,
            )
            snapshot.copy(windows = windows)
        }
        if (shouldNotify) {
            val label = graph.credentialFor(accountId)?.accountIdentifier(updated)
            graph.notifier.notifyReset(
                accountId = accountId,
                provider = provider,
                windowId = windowId,
                kind = state.kind,
                groupName = state.groupName,
                accountLabel = label,
            )
        }
        graph.usageRepository.reloadSnapshot()
        graph.syncScheduler.enqueueImmediateSync(accountId)
    }
}
