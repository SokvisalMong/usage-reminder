package com.vizzy.usagereminder.alarms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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
const val EXTRA_PROVIDER = "extra_provider"
const val EXTRA_KIND = "extra_kind"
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
        provider: Provider,
        windows: Map<WindowKind, WindowState>,
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        for (kind in provider.windows) {
            cancel(provider, kind)
            if (!settings.isReminderEnabled(provider, kind)) continue
            val state = windows[kind] ?: continue
            val resetAt = state.resetAtMs ?: continue
            if (!UsageStateMachine.shouldScheduleResetAlarm(state, nowMs)) continue

            if (settings.onlyWhenLimitHit) {
                val precheckAt = resetAt - PRECHECK_LEAD_MS
                if (precheckAt > nowMs + 5_000L) {
                    schedule(provider, kind, Trigger.PRECHECK, precheckAt, resetAt)
                }
            }
            schedule(provider, kind, Trigger.RESET, resetAt + RESET_GRACE_MS, resetAt)
        }
    }

    fun scheduleSingleReset(provider: Provider, kind: WindowKind, resetAtMs: Long) {
        schedule(provider, kind, Trigger.RESET, resetAtMs + RESET_GRACE_MS, resetAtMs)
    }

    fun cancelProvider(provider: Provider) {
        for (kind in provider.windows) cancel(provider, kind)
    }

    fun cancelAll() {
        for (provider in Provider.entries) cancelProvider(provider)
    }

    private fun cancel(provider: Provider, kind: WindowKind) {
        for (trigger in Trigger.entries) {
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                requestCode(provider, kind, trigger),
                intentFor(provider, kind, trigger, 0L),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: continue
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun schedule(provider: Provider, kind: WindowKind, trigger: Trigger, triggerAtMs: Long, resetAtMs: Long) {
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode(provider, kind, trigger),
            intentFor(provider, kind, trigger, resetAtMs),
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

    private fun intentFor(provider: Provider, kind: WindowKind, trigger: Trigger, resetAtMs: Long): Intent =
        Intent(appContext, ResetAlarmReceiver::class.java)
            .setAction(ACTION_RESET_ALARM)
            .putExtra(EXTRA_PROVIDER, provider.key)
            .putExtra(EXTRA_KIND, kind.key)
            .putExtra(EXTRA_TRIGGER, trigger.key)
            .putExtra(EXTRA_RESET_AT, resetAtMs)

    private fun requestCode(provider: Provider, kind: WindowKind, trigger: Trigger): Int =
        provider.ordinal * 1000 + kind.ordinal * 10 + trigger.ordinal
}
