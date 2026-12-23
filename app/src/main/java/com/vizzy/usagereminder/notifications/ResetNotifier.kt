package com.vizzy.usagereminder.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vizzy.usagereminder.MainActivity
import com.vizzy.usagereminder.R
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.compactGroupName

class ResetNotifier(private val context: Context) {
    private val appContext = context.applicationContext

    fun ensureChannel() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.notification_channel_resets_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = appContext.getString(R.string.notification_channel_resets_desc)
            enableLights(true)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    fun notifyReset(
        accountId: AccountId,
        provider: Provider,
        windowId: String,
        kind: WindowKind,
        groupName: String? = null,
        accountLabel: String? = null,
    ): Boolean {
        val windowLabel = when (kind) {
            WindowKind.FIVE_HOUR -> "5-hour"
            WindowKind.WEEKLY -> "weekly"
            WindowKind.MONTHLY -> "monthly"
        }
        val label = groupName?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "${compactGroupName(it)} $windowLabel" }
            ?: windowLabel
        val service = provider.shortName
        val title = "$service $label limit reset"
        val accountPart = accountLabel?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        val body = "Your $label $service usage limit$accountPart has been reset. You can use $service again."
        return post(notificationId(accountId, windowId), title, body)
    }

    fun notifyTest(): Boolean = post(
        id = TEST_NOTIFICATION_ID,
        title = "Notifications are working",
        body = "Usage Reminder will let you know when your connected usage limits reset.",
    )

    @SuppressLint("MissingPermission")
    private fun post(id: Int, title: String, body: String): Boolean {
        ensureChannel()
        if (!canNotify()) return false
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setColor(ContextCompat.getColor(appContext, R.color.widget_accent))
            .build()
        return try {
            NotificationManagerCompat.from(appContext).notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        const val CHANNEL_ID = "usage_resets"
        private const val TEST_NOTIFICATION_ID = 1099

        fun notificationId(accountId: AccountId, windowId: String): Int {
            val hash = ((accountId.value + "|" + windowId).hashCode()) and 0x7FFFFFFF
            return if (hash == TEST_NOTIFICATION_ID) hash + 1 else hash
        }
    }
}
