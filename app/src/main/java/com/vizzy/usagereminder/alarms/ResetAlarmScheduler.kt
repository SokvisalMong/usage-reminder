package com.vizzy.usagereminder.alarms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.UsageStateMachine
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowState

enum class Trigger(val key: String) {
    RESET("reset"),
    PRECHECK("precheck");

    companion object {
        fun fromKey(key: String?): Trigger? = entries.firstOrNull { it.key == key }
    }
}

const val ACTION_RESET_ALARM = "com.vizzy.usagereminder.action.RESET_ALARM"
const val EXTRA_ACCOUNT_ID = "extra_account_id"
const val EXTRA_PROVIDER = "extra_provider"
const val EXTRA_KIND = "extra_kind"
const val EXTRA_WINDOW_ID = "extra_window_id"
const val EXTRA_TRIGGER = "extra_trigger"
const val EXTRA_RESET_AT = "extra_reset_at"

/** Delay after the reset timestamp so the server has actually rolled the window over. */
const val RESET_GRACE_MS = 2_000L

/** How long before the reset a pre-check sync runs when "only when limit was hit" is enabled. */
const val PRECHECK_LEAD_MS = 60_000L

/** Tolerance for inexact alarms that fire slightly before the reset time. */
const val EARLY_TOLERANCE_MS = 5_000L

class ResetAlarmScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    fun rescheduleAll(
        accountId: AccountId,
        provider: Provider,
        windows: Map<String, WindowState>,
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val windowIds = LinkedHashSet<String>()
        windowIds += windows.keys
        provider.windows.forEach { windowIds += it.key }
        for (windowId in windowIds) cancel(accountId, provider, windowId)
        for (kind in provider.windows) cancelLegacyProviderAlarm(provider, kind)

        for (state in windows.values) {
            val windowId = state.id.ifBlank { state.kind.key }
            if (!settings.isReminderEnabled(accountId, windowId)) continue
            val resetAt = state.resetAtMs ?: continue
            if (!UsageStateMachine.shouldScheduleResetAlarm(state, nowMs)) continue

            if (settings.onlyWhenLimitHit && state.needsLimitCheck()) {
                val precheckAt = resetAt - PRECHECK_LEAD_MS
                if (precheckAt > nowMs + 5_000L) {
                    schedule(
                        accountId = accountId,
                        provider = provider,
                        windowId = windowId,
                        kind = state.kind,
                        trigger = Trigger.PRECHECK,
                        triggerAtMs = precheckAt,
                        resetAtMs = resetAt,
                    )
                }
            }
            schedule(
                accountId = accountId,
                provider = provider,
                windowId = windowId,
                kind = state.kind,
                trigger = Trigger.RESET,
                triggerAtMs = resetAt + RESET_GRACE_MS,
                resetAtMs = resetAt,
            )
        }
    }

    fun cancelWindow(accountId: AccountId, provider: Provider, windowId: String) {
        for (trigger in Trigger.entries) cancel(accountId, provider, windowId, trigger)
    }

    fun scheduleSingleReset(
        accountId: AccountId,
        provider: Provider,
        windowId: String,
        kind: WindowKind,
        resetAtMs: Long,
    ) {
        schedule(
            accountId = accountId,
            provider = provider,
            windowId = windowId,
            kind = kind,
            trigger = Trigger.RESET,
            triggerAtMs = resetAtMs + RESET_GRACE_MS,
            resetAtMs = resetAtMs,
        )
    }

    fun cancelAccount(accountId: AccountId, provider: Provider, windowIds: Collection<String>) {
        val ids = LinkedHashSet<String>()
        ids += windowIds
        provider.windows.forEach { ids += it.key }
        for (windowId in ids) cancelWindow(accountId, provider, windowId)
        for (kind in provider.windows) cancelLegacyProviderAlarm(provider, kind)
    }

    private fun cancel(accountId: AccountId, provider: Provider, windowId: String) {
        for (trigger in Trigger.entries) cancel(accountId, provider, windowId, trigger)
    }

    private fun cancel(accountId: AccountId, provider: Provider, windowId: String, trigger: Trigger) {
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode(accountId, windowId, trigger),
            intentFor(accountId, provider, windowId, WindowKind.fromKey(windowId), trigger, 0L),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    /** Cancels alarms scheduled by the pre-multi-account provider-keyed request codes. */
    private fun cancelLegacyProviderAlarm(provider: Provider, kind: WindowKind) {
        val legacyAccountId = AccountId.legacy(provider)
        for (trigger in Trigger.entries) {
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                legacyRequestCode(provider, kind, trigger),
                intentFor(legacyAccountId, provider, kind.key, kind, trigger, 0L),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: continue
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun schedule(
        accountId: AccountId,
        provider: Provider,
        windowId: String,
        kind: WindowKind,
        trigger: Trigger,
        triggerAtMs: Long,
        resetAtMs: Long,
    ) {
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode(accountId, windowId, trigger),
            intentFor(accountId, provider, windowId, kind, trigger, resetAtMs),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exact = canScheduleExact()
        if (exact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        } else {
            // Only reachable on Android 12+ without "Alarms & reminders" access: may be delayed.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        }
    }

    private fun intentFor(
        accountId: AccountId,
        provider: Provider,
        windowId: String,
        kind: WindowKind?,
        trigger: Trigger,
        resetAtMs: Long,
    ): Intent = Intent(appContext, ResetAlarmReceiver::class.java)
        .setAction(ACTION_RESET_ALARM)
        .putExtra(EXTRA_ACCOUNT_ID, accountId.value)
        .putExtra(EXTRA_PROVIDER, provider.key)
        .putExtra(EXTRA_WINDOW_ID, windowId)
        .putExtra(EXTRA_KIND, kind?.key ?: WindowKind.fromKey(windowId)?.key)
        .putExtra(EXTRA_TRIGGER, trigger.key)
        .putExtra(EXTRA_RESET_AT, resetAtMs)

    private fun requestCode(accountId: AccountId, windowId: String, trigger: Trigger): Int {
        val kind = WindowKind.fromKey(windowId)
        return if (kind != null) {
            NEW_REQUEST_CODE_BASE +
                ((accountId.value.hashCode() * 31 + kind.ordinal * Trigger.entries.size + trigger.ordinal) and 0x0FFFFFFF)
        } else {
            NEW_REQUEST_CODE_BASE +
                (((accountId.value + "|" + windowId).hashCode() * 31 + trigger.ordinal) and 0x0FFFFFFF)
        }
    }

    private fun legacyRequestCode(provider: Provider, kind: WindowKind, trigger: Trigger): Int =
        provider.ordinal * 1000 + kind.ordinal * 10 + trigger.ordinal

    private companion object {
        /** Keeps hashed request codes clear of the old provider-keyed range (below 3000). */
        const val NEW_REQUEST_CODE_BASE = 10_000
    }
}

/** Once a window is exhausted a precheck cannot change the reminder decision. */
internal fun WindowState.needsLimitCheck(): Boolean = !hitLimit && (usedPercent ?: 0) < 100
