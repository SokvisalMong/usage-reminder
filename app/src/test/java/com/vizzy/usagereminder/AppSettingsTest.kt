package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    private val codexAccount = AccountId.legacy(Provider.CODEX)
    private val secondCodexAccount = AccountId("codex-second")
    private val openCodeAccount = AccountId.legacy(Provider.OPENCODE_GO)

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
}
