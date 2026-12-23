package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.widget.CompactRingCenter
import com.vizzy.usagereminder.widget.WidgetConfig
import com.vizzy.usagereminder.widget.WidgetFormat
import com.vizzy.usagereminder.widget.WidgetLayoutKind
import com.vizzy.usagereminder.widget.WidgetWindow
import com.vizzy.usagereminder.widget.resolveWidgetAccount
import com.vizzy.usagereminder.widget.selectWidgetLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class WidgetModelsTest {
    private val utc = ZoneId.of("UTC")
    private val us = Locale.US
    private val now = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli()
    private val todayReset = Instant.parse("2026-12-18T18:02:00Z").toEpochMilli()
    private val saturdayReset = Instant.parse("2026-12-19T18:02:00Z").toEpochMilli()
    private val nextFridayReset = Instant.parse("2026-12-25T18:02:00Z").toEpochMilli()

    @Test
    fun displaysUsedOrFreePercent() {
        assertEquals(49, WidgetFormat.displayPercent(49, inverseUsage = false))
        assertEquals(51, WidgetFormat.displayPercent(49, inverseUsage = true))
        assertEquals(0, WidgetFormat.displayPercent(0, inverseUsage = false))
        assertEquals(100, WidgetFormat.displayPercent(0, inverseUsage = true))
        assertEquals(100, WidgetFormat.displayPercent(140, inverseUsage = false))
        assertEquals(0, WidgetFormat.displayPercent(140, inverseUsage = true))
        assertNull(WidgetFormat.displayPercent(null, inverseUsage = true))
    }

    @Test
    fun formatsUsageLines() {
        assertEquals("49%", WidgetFormat.percentText(49))
        assertEquals("—", WidgetFormat.percentText(null))
        assertEquals("49% used", WidgetFormat.usageLine(49, inverseUsage = false))
        assertEquals("51% free", WidgetFormat.usageLine(49, inverseUsage = true))
        assertEquals("No usage data", WidgetFormat.usageLine(null, inverseUsage = false))
    }

    @Test
    fun formatsStatusLabels() {
        assertEquals("No data", WidgetFormat.statusLabel(null))
        assertEquals("Available", WidgetFormat.statusLabel(0))
        assertEquals("Available", WidgetFormat.statusLabel(79))
        assertEquals("Near limit", WidgetFormat.statusLabel(80))
        assertEquals("Limit reached", WidgetFormat.statusLabel(100))
        assertEquals("Limit reached", WidgetFormat.statusLabel(42, hitLimit = true))
        assertEquals("Available", WidgetFormat.statusLabel(42, hitLimit = false))
    }

    @Test
    fun formatsResetTimesRelativeToLocalDay() {
        assertEquals("6:02\u00A0PM", WidgetFormat.clockTime(todayReset, us, utc))
        assertFalse(WidgetFormat.clockTime(todayReset, us, utc).contains(' '))

        assertEquals("today", WidgetFormat.resetDaySuffix(todayReset, now, us, utc))
        assertEquals("Resets today", WidgetFormat.resetLine(todayReset, now, us, utc))
        assertEquals("Resets 6:02\u00A0PM", WidgetFormat.resetFooterLine(todayReset, now, us, utc))
        assertEquals("Resets today at 6:02\u00A0PM", WidgetFormat.resetDescription(todayReset, now, us, utc))

        assertEquals("Sat", WidgetFormat.resetDaySuffix(saturdayReset, now, us, utc))
        assertEquals("Resets Sat", WidgetFormat.resetLine(saturdayReset, now, us, utc))
        assertEquals("Resets Sat 6:02\u00A0PM", WidgetFormat.resetFooterLine(saturdayReset, now, us, utc))
        assertEquals("Resets Sat at 6:02\u00A0PM", WidgetFormat.resetDescription(saturdayReset, now, us, utc))

        assertEquals("Dec 25", WidgetFormat.resetDaySuffix(nextFridayReset, now, us, utc))
        assertEquals("Resets Dec 25", WidgetFormat.resetLine(nextFridayReset, now, us, utc))
        assertEquals("Resets Dec 25 6:02\u00A0PM", WidgetFormat.resetFooterLine(nextFridayReset, now, us, utc))
    }

    @Test
    fun resetSuffixUsesLocalCalendarDay() {
        val localNow = Instant.parse("2026-12-18T23:30:00Z").toEpochMilli()
        val localReset = Instant.parse("2026-12-19T00:30:00Z").toEpochMilli()
        val pacific = ZoneId.of("America/Los_Angeles")

        assertEquals("Sat", WidgetFormat.resetDaySuffix(localReset, localNow, us, utc))
        assertEquals("today", WidgetFormat.resetDaySuffix(localReset, localNow, us, pacific))
        assertEquals("4:30\u00A0PM", WidgetFormat.clockTime(localReset, us, pacific))
        assertEquals("Resets 4:30\u00A0PM", WidgetFormat.resetFooterLine(localReset, localNow, us, pacific))
    }

    @Test
    fun handlesMissingAndPassedResets() {
        assertEquals("No reset time", WidgetFormat.resetLine(null, now, us, utc))
        assertEquals("No reset time", WidgetFormat.resetFooterLine(null, now, us, utc))
        assertEquals("No reset time", WidgetFormat.resetDescription(null, now, us, utc))

        val passed = now - 1
        assertEquals("Resetting…", WidgetFormat.resetLine(passed, now, us, utc))
        assertEquals("Resetting…", WidgetFormat.resetFooterLine(passed, now, us, utc))
        assertEquals("Resetting now", WidgetFormat.resetDescription(passed, now, us, utc))
    }

    @Test
    fun formatsSingleTitles() {
        assertEquals("Codex 5-hour", WidgetFormat.singleTitle(Provider.CODEX, WindowKind.FIVE_HOUR))
        assertEquals("Codex Weekly", WidgetFormat.singleTitle(Provider.CODEX, WindowKind.WEEKLY))
        assertEquals("OpenCode Go Monthly", WidgetFormat.singleTitle(Provider.OPENCODE_GO, WindowKind.MONTHLY))
        assertEquals("Claude Weekly", WidgetFormat.singleTitle(Provider.CLAUDE, WindowKind.WEEKLY))
        assertEquals(
            "Antigravity Gemini Weekly",
            WidgetFormat.singleTitle(Provider.ANTIGRAVITY, WindowKind.WEEKLY, "Gemini Models"),
        )
        assertEquals(
            "Antigravity Claude & GPT 5-hour",
            WidgetFormat.singleTitle(Provider.ANTIGRAVITY, WindowKind.FIVE_HOUR, "Claude and GPT models"),
        )
    }

    @Test
    fun resolvesWidgetAccountForLegacyAndMultiAccountConfigs() {
        val legacyCodex = AccountRef(AccountId.legacy(Provider.CODEX), Provider.CODEX)
        val secondCodex = AccountRef(AccountId("codex-second"), Provider.CODEX)
        val openCode = AccountRef(AccountId("opencode-first"), Provider.OPENCODE_GO)
        val accounts = listOf(secondCodex, legacyCodex, openCode)

        // Legacy provider-only widget prefers the migrated account id.
        assertEquals(
            legacyCodex.id,
            resolveWidgetAccount(WidgetConfig(provider = Provider.CODEX), accounts)?.id,
        )
        // Provider-only widget without a legacy account takes the first matching provider.
        assertEquals(
            openCode.id,
            resolveWidgetAccount(WidgetConfig(provider = Provider.OPENCODE_GO), listOf(secondCodex, openCode))?.id,
        )
        // Explicit account selection never falls back to a different account.
        val explicit = WidgetConfig(accountId = secondCodex.id, provider = Provider.CODEX)
        assertEquals(secondCodex.id, resolveWidgetAccount(explicit, accounts)?.id)
        assertNull(resolveWidgetAccount(WidgetConfig(accountId = AccountId("removed")), accounts))
        // Provider-only config returns null when nothing for that provider is connected.
        assertNull(resolveWidgetAccount(WidgetConfig(provider = Provider.OPENCODE_GO), listOf(secondCodex)))
    }

    @Test
    fun mapsLegacyWindowKeys() {
        assertEquals(WidgetWindow.ALL, WidgetWindow.fromKey("both"))
        assertEquals(WidgetWindow.ALL, WidgetWindow.fromKey("all"))
        assertEquals(WidgetWindow.MONTHLY, WidgetWindow.fromKey("monthly"))
        assertEquals(WidgetWindow.FIVE_HOUR, WidgetWindow.fromKey(null))
    }

    @Test
    fun dynamicAntigravityWindowSelectionsChooseLayouts() {
        val single = WidgetConfig(
            provider = Provider.ANTIGRAVITY,
            window = WidgetWindow.ALL,
            windowIds = listOf("gemini-weekly"),
        )
        val pair = WidgetConfig(
            provider = Provider.ANTIGRAVITY,
            window = WidgetWindow.ALL,
            windowIds = listOf("gemini-weekly", "gemini-5h"),
        )

        assertEquals(WidgetLayoutKind.LANDSCAPE_SINGLE, selectWidgetLayout(single, 250, 110))
        assertEquals(WidgetLayoutKind.SQUARE_SINGLE, selectWidgetLayout(single, 140, 140))
        assertEquals(WidgetLayoutKind.LANDSCAPE_BOTH, selectWidgetLayout(pair, 250, 110))
        assertEquals(WidgetLayoutKind.SQUARE_BOTH, selectWidgetLayout(pair, 160, 160))
        assertEquals(WidgetLayoutKind.SQUARE_BOTH_SMALL, selectWidgetLayout(pair, 110, 110))
    }

    @Test
    fun selectsLayoutFromConfigAndBounds() {
        val five = WidgetConfig(window = WidgetWindow.FIVE_HOUR, ringCenter = CompactRingCenter.RESET_TIME)
        val weekly = WidgetConfig(window = WidgetWindow.WEEKLY)
        val both = WidgetConfig(window = WidgetWindow.ALL)

        assertEquals(WidgetLayoutKind.LANDSCAPE_SINGLE, selectWidgetLayout(five, 250, 110))
        assertEquals(WidgetLayoutKind.LANDSCAPE_SINGLE, selectWidgetLayout(weekly, 300, 140))
        assertEquals(WidgetLayoutKind.LANDSCAPE_BOTH, selectWidgetLayout(both, 250, 110))

        assertEquals(WidgetLayoutKind.SQUARE_SINGLE_SMALL, selectWidgetLayout(five, 110, 110))
        assertEquals(WidgetLayoutKind.SQUARE_SINGLE, selectWidgetLayout(five, 140, 140))
        assertEquals(WidgetLayoutKind.SQUARE_SINGLE_LARGE, selectWidgetLayout(five, 200, 200))
        assertEquals(WidgetLayoutKind.SQUARE_SINGLE, selectWidgetLayout(weekly, 170, 150))
        assertEquals(WidgetLayoutKind.SQUARE_BOTH_SMALL, selectWidgetLayout(both, 110, 110))
        assertEquals(WidgetLayoutKind.SQUARE_BOTH, selectWidgetLayout(both, 160, 160))

        // Too narrow for the two-column card even though it is wider than tall.
        assertEquals(WidgetLayoutKind.SQUARE_SINGLE_SMALL, selectWidgetLayout(five, 180, 110))
        assertEquals(WidgetLayoutKind.SQUARE_BOTH_SMALL, selectWidgetLayout(both, 180, 110))

        // OpenCode Go has three windows, so its combined widget uses the triple layouts.
        val openCodeAll = WidgetConfig(provider = Provider.OPENCODE_GO, window = WidgetWindow.ALL)
        assertEquals(WidgetLayoutKind.LANDSCAPE_TRIPLE, selectWidgetLayout(openCodeAll, 250, 110))
        assertEquals(WidgetLayoutKind.SQUARE_TRIPLE_SMALL, selectWidgetLayout(openCodeAll, 110, 110))
        assertEquals(WidgetLayoutKind.SQUARE_TRIPLE, selectWidgetLayout(openCodeAll, 160, 160))

        val openCodeMonthly = WidgetConfig(provider = Provider.OPENCODE_GO, window = WidgetWindow.MONTHLY)
        assertEquals(WidgetLayoutKind.LANDSCAPE_SINGLE, selectWidgetLayout(openCodeMonthly, 250, 110))
        assertEquals(WidgetLayoutKind.SQUARE_SINGLE, selectWidgetLayout(openCodeMonthly, 150, 150))
    }
}
