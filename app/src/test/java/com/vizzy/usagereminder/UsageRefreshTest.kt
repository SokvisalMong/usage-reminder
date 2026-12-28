package com.vizzy.usagereminder

import com.vizzy.usagereminder.alarms.PRECHECK_LEAD_MS
import com.vizzy.usagereminder.alarms.needsLimitCheck
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.network.RefreshBlock
import com.vizzy.usagereminder.network.refreshBlock
import com.vizzy.usagereminder.repository.isFreshForSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageRefreshTest {
    @Test
    fun disconnectedLocalOnlyAndUnvalidatedNetworksAreOfflineEvenOnWifi() {
        for (wifiOnly in listOf(false, true)) {
            assertEquals(RefreshBlock.OFFLINE, refreshBlock(false, false, false, wifiOnly))
            assertEquals(RefreshBlock.OFFLINE, refreshBlock(false, true, true, wifiOnly))
            assertEquals(RefreshBlock.OFFLINE, refreshBlock(true, false, true, wifiOnly))
        }
    }

    @Test
    fun wifiOnlyChecksTransportEvenWhenTheConnectionHasInternet() {
        assertEquals(RefreshBlock.WIFI_REQUIRED, refreshBlock(true, true, wifi = false, wifiOnly = true))
        assertNull(refreshBlock(true, true, wifi = true, wifiOnly = true))
        assertNull(refreshBlock(true, true, wifi = false, wifiOnly = false))
        assertNull(refreshBlock(true, true, wifi = true, wifiOnly = false))
    }

    @Test
    fun onlyRecentSuccessfulReadsCanBeReused() {
        val now = 100_000L
        val snapshot = UsageSnapshot(lastUpdatedAtMs = now)
        assertTrue(snapshot.isFreshForSync(now + 59_999, precheck = false))
        assertFalse(snapshot.isFreshForSync(now + 60_000, precheck = false))
        assertFalse(snapshot.isFreshForSync(now - 1, precheck = false))
        assertFalse(snapshot.copy(lastError = "retry").isFreshForSync(now, precheck = false))
        assertFalse(UsageSnapshot().isFreshForSync(now, precheck = false))
    }

    @Test
    fun aRecentReadCannotSuppressAPrecheckOrTheRefreshAfterAReset() {
        val reset = 200_000L
        val precheck = reset - PRECHECK_LEAD_MS
        val window = WindowState(WindowKind.FIVE_HOUR, usedPercent = 82, resetAtMs = reset)
        val beforeCheck = UsageSnapshot(
            lastUpdatedAtMs = precheck - 1_000,
            windows = mapOf(window.id to window),
        )
        assertTrue(beforeCheck.isFreshForSync(precheck, precheck = false))
        assertFalse(beforeCheck.isFreshForSync(precheck, precheck = true))
        val afterCheck = beforeCheck.copy(
            lastUpdatedAtMs = reset - 5_000,
            windows = mapOf(window.id to window.copy(notifiedResetAtMs = reset)),
        )
        assertTrue(afterCheck.isFreshForSync(reset - 1, precheck = true))
        assertFalse(afterCheck.isFreshForSync(reset, precheck = true))
        assertFalse(afterCheck.isFreshForSync(reset + 2_000, precheck = false))
    }

    @Test
    fun exhaustedWindowsDoNotNeedAPreResetWakeup() {
        val window = WindowState(WindowKind.WEEKLY, usedPercent = 98)
        assertTrue(window.needsLimitCheck())
        assertFalse(window.copy(hitLimit = true).needsLimitCheck())
        assertFalse(window.copy(usedPercent = 100).needsLimitCheck())
    }
}
