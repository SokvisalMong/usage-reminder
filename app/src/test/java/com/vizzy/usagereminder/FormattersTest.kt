package com.vizzy.usagereminder

import com.vizzy.usagereminder.ui.formatUserCode
import com.vizzy.usagereminder.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {
    @Test
    fun countdownTicksOnlyWhenDisplayedTimeChanges() {
        assertEquals(null, Formatters.nextCountdownTickMs(-1L))
        assertEquals(null, Formatters.nextCountdownTickMs(0L))
        assertEquals(450L, Formatters.nextCountdownTickMs(450L))
        assertEquals(451L, Formatters.nextCountdownTickMs(125_450L))
        assertEquals(1L, Formatters.nextCountdownTickMs(3_600_000L))
        assertEquals(60_000L, Formatters.nextCountdownTickMs(3_659_999L))
        assertEquals(1L, Formatters.nextCountdownTickMs(86_400_000L))
        assertEquals(3_600_000L, Formatters.nextCountdownTickMs(89_999_999L))
    }

    @Test
    fun formatsCountdowns() {
        assertEquals("0s", Formatters.formatCountdown(-5_000L))
        assertEquals("59s", Formatters.formatCountdown(59_000L))
        assertEquals("2m 5s", Formatters.formatCountdown(125_000L))
        assertEquals("1h 0m", Formatters.formatCountdown(3_600_000L))
        assertEquals("4h 30m", Formatters.formatCountdown((4 * 3600 + 30 * 60) * 1000L))
        assertEquals("2d 3h", Formatters.formatCountdown((2 * 86_400 + 3 * 3600) * 1000L))
    }

    @Test
    fun formatsClockTimes() {
        assertEquals("12:00 AM", Formatters.formatClockTime(0))
        assertEquals("7:00 AM", Formatters.formatClockTime(7 * 60))
        assertEquals("12:00 PM", Formatters.formatClockTime(12 * 60))
        assertEquals("10:30 PM", Formatters.formatClockTime(22 * 60 + 30))
        assertEquals("11:59 PM", Formatters.formatClockTime(23 * 60 + 59))
    }

    @Test
    fun formatsPlanNames() {
        assertEquals("ChatGPT Plus", Formatters.formatPlan("plus"))
        assertEquals("ChatGPT Pro", Formatters.formatPlan("PRO"))
        assertEquals("ChatGPT Team", Formatters.formatPlan("team"))
        assertEquals("Education", Formatters.formatPlan("education"))
        assertEquals("OpenCode Go", Formatters.formatPlan("opencode-go"))
        assertEquals("OpenCode Go", Formatters.formatPlan("opencode_go"))
        assertEquals(null, Formatters.formatPlan(null))
        assertEquals(null, Formatters.formatPlan("  "))
    }

    @Test
    fun masksApiKeys() {
        assertEquals("••••1234", Formatters.maskApiKey("sk-abcdef1234"))
        assertEquals("••••1234", Formatters.maskApiKey("  ab1234  "))
        assertEquals("••••", Formatters.maskApiKey("abcd"))
        assertEquals("••••", Formatters.maskApiKey(""))
    }

    @Test
    fun formatsUserCode() {
        assertEquals("ABCD-1234", formatUserCode("ABCD1234"))
        assertEquals("ABCD-1234", formatUserCode(" ABCD-1234 "))
        assertEquals("ABC123", formatUserCode("ABC123"))
    }
}
