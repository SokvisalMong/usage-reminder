package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun remindersDefaultToEnabled() {
        val settings = AppSettings()
        for (provider in Provider.entries) {
            for (kind in provider.windows) {
                assertTrue(settings.isReminderEnabled(provider, kind))
            }
        }
    }

    @Test
    fun togglingOneWindowLeavesOthersAndProvidersUntouched() {
        val settings = AppSettings()
            .withReminderEnabled(Provider.CODEX, WindowKind.WEEKLY, false)

        assertTrue(settings.isReminderEnabled(Provider.CODEX, WindowKind.FIVE_HOUR))
        assertFalse(settings.isReminderEnabled(Provider.CODEX, WindowKind.WEEKLY))
        assertTrue(settings.isReminderEnabled(Provider.OPENCODE_GO, WindowKind.WEEKLY))
        assertTrue(settings.isReminderEnabled(Provider.OPENCODE_GO, WindowKind.MONTHLY))
    }

    @Test
    fun reEnablingRestoresReminder() {
        val settings = AppSettings()
            .withReminderEnabled(Provider.OPENCODE_GO, WindowKind.MONTHLY, false)
            .withReminderEnabled(Provider.OPENCODE_GO, WindowKind.MONTHLY, true)

        assertTrue(settings.isReminderEnabled(Provider.OPENCODE_GO, WindowKind.MONTHLY))
    }
}
