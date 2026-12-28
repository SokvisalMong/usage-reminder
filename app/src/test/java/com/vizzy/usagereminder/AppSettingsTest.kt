package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    private val codexAccount = AccountId.legacy(Provider.CODEX)
    private val secondCodexAccount = AccountId("codex-second")
    private val openCodeAccount = AccountId.legacy(Provider.OPENCODE_GO)

    @Test
    fun backgroundRefreshDefaultsToPausingOnLowBattery() {
        val settings = AppSettings()

        assertTrue(settings.batteryNotLow)
        assertFalse(settings.chargingOnly)
        assertFalse(settings.wifiOnly)
    }

    @Test
    fun togglingAReminderPreservesGlobalRefreshPreferences() {
        val settings = AppSettings(wifiOnly = true, batteryNotLow = false, chargingOnly = true)
            .withReminderEnabled(codexAccount, WindowKind.WEEKLY, false)

        assertTrue(settings.wifiOnly)
        assertFalse(settings.batteryNotLow)
        assertTrue(settings.chargingOnly)
    }

    @Test
    fun remindersDefaultToEnabled() {
        val settings = AppSettings()
        for (provider in Provider.entries) {
            for (kind in provider.windows) {
                assertTrue(settings.isReminderEnabled(codexAccount, kind))
                assertTrue(settings.isReminderEnabled(secondCodexAccount, kind))
                assertTrue(settings.isReminderEnabled(openCodeAccount, kind))
            }
        }
    }

    @Test
    fun togglingOneWindowLeavesOthersAndProvidersUntouched() {
        val settings = AppSettings()
            .withReminderEnabled(codexAccount, WindowKind.WEEKLY, false)

        assertTrue(settings.isReminderEnabled(codexAccount, WindowKind.FIVE_HOUR))
        assertFalse(settings.isReminderEnabled(codexAccount, WindowKind.WEEKLY))
        assertTrue(settings.isReminderEnabled(openCodeAccount, WindowKind.WEEKLY))
        assertTrue(settings.isReminderEnabled(openCodeAccount, WindowKind.MONTHLY))
    }

    @Test
    fun remindersAreScopedPerAccountOfSameProvider() {
        val settings = AppSettings()
            .withReminderEnabled(codexAccount, WindowKind.WEEKLY, false)
            .withReminderEnabled(secondCodexAccount, WindowKind.FIVE_HOUR, false)

        assertFalse(settings.isReminderEnabled(codexAccount, WindowKind.WEEKLY))
        assertTrue(settings.isReminderEnabled(codexAccount, WindowKind.FIVE_HOUR))
        assertFalse(settings.isReminderEnabled(secondCodexAccount, WindowKind.FIVE_HOUR))
        assertTrue(settings.isReminderEnabled(secondCodexAccount, WindowKind.WEEKLY))
        assertTrue(settings.isReminderEnabled(openCodeAccount, WindowKind.WEEKLY))
    }

    @Test
    fun reEnablingRestoresReminder() {
        val settings = AppSettings()
            .withReminderEnabled(openCodeAccount, WindowKind.MONTHLY, false)
            .withReminderEnabled(openCodeAccount, WindowKind.MONTHLY, true)

        assertTrue(settings.isReminderEnabled(openCodeAccount, WindowKind.MONTHLY))
    }

    @Test
    fun remindersSupportDynamicWindowIdsPerAccount() {
        val antigravity = AccountId("antigravity-account")
        val settings = AppSettings()
            .withReminderEnabled(antigravity, "gemini-weekly", false)
            .withReminderEnabled(antigravity, "3p-5h", false)

        assertFalse(settings.isReminderEnabled(antigravity, "gemini-weekly"))
        assertTrue(settings.isReminderEnabled(antigravity, "gemini-5h"))
        assertFalse(settings.isReminderEnabled(antigravity, "3p-5h"))
        assertTrue(settings.isReminderEnabled(antigravity, "3p-weekly"))
    }

    @Test
    fun quietHoursAreOffByDefault() {
        val settings = AppSettings()

        // 2026-12-19 is a Saturday.
        assertFalse(settings.isNotificationMutedAt(epochAt(19, 23), utc))
        assertFalse(settings.isNotificationMutedAt(epochAt(18, 12), utc))
    }

    @Test
    fun quietHoursMuteOvernightWindow() {
        val settings = AppSettings(quietHoursEnabled = true)

        assertFalse(settings.isNotificationMutedAt(epochAt(18, 21, 59), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(18, 22), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(18, 23, 30), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(19, 0), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(19, 6, 59), utc))
        assertFalse(settings.isNotificationMutedAt(epochAt(19, 7), utc))
        assertFalse(settings.isNotificationMutedAt(epochAt(18, 12), utc))
    }

    @Test
    fun quietHoursSupportSameDayWindow() {
        val settings = AppSettings(
            quietHoursEnabled = true,
            quietHoursStartMinute = 13 * 60,
            quietHoursEndMinute = 15 * 60,
        )

        assertFalse(settings.isNotificationMutedAt(epochAt(18, 12, 59), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(18, 13), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(18, 14, 59), utc))
        assertFalse(settings.isNotificationMutedAt(epochAt(18, 15), utc))
    }

    @Test
    fun equalQuietHoursBoundsMuteAllDay() {
        val settings = AppSettings(
            quietHoursEnabled = true,
            quietHoursStartMinute = 10 * 60,
            quietHoursEndMinute = 10 * 60,
        )

        assertTrue(settings.isNotificationMutedAt(epochAt(18, 9, 59), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(18, 10), utc))
        assertTrue(settings.isNotificationMutedAt(epochAt(18, 23), utc))
    }

    @Test
    fun configuredDaysOffMuteWithoutQuietHours() {
        val settings = AppSettings(
            notificationOffDays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
        )

        assertTrue(settings.isNotificationMutedAt(epochAt(19, 12), utc)) // Saturday
        assertTrue(settings.isNotificationMutedAt(epochAt(20, 12), utc)) // Sunday
        assertFalse(settings.isNotificationMutedAt(epochAt(21, 12), utc)) // Monday
        assertFalse(settings.isNotificationMutedAt(epochAt(18, 12), utc)) // Friday
    }

    @Test
    fun quietHoursUseLocalWallClock() {
        val settings = AppSettings(quietHoursEnabled = true)
        val instant = epochAt(18, 23) // Friday 23:00 UTC

        assertTrue(settings.isNotificationMutedAt(instant, utc))
        // Same instant is Saturday 08:00 in Tokyo, outside the 10 PM–7 AM window.
        assertFalse(settings.isNotificationMutedAt(instant, ZoneId.of("Asia/Tokyo")))
    }

    private fun epochAt(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 12, day, hour, minute)
            .atZone(utc)
            .toInstant()
            .toEpochMilli()

    private companion object {
        val utc: ZoneId = ZoneId.of("UTC")
    }
}
