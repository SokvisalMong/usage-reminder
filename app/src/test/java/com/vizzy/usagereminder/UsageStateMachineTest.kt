package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.ResetEvent
import com.vizzy.usagereminder.data.UsageStateMachine
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowObservation
import com.vizzy.usagereminder.data.WindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageStateMachineTest {
    private val now = 1_000_000L
    private val WINDOW_MS = 18_000_000L

    @Test
    fun firstObservationCreatesStateWithoutEvent() {
        val result = UsageStateMachine.reduce(
            kind = WindowKind.FIVE_HOUR,
            prev = null,
            observation = WindowObservation(usedPercent = 42, resetAtMs = 1_500_000L),
            nowMs = now,
        )
        assertNull(result.event)
        assertEquals(42, result.state.usedPercent)
        assertEquals(1_500_000L, result.state.resetAtMs)
        assertNull(result.state.notifiedResetAtMs)
        assertFalse(result.state.hitLimit)
        assertTrue(UsageStateMachine.shouldScheduleResetAlarm(result.state, now))
    }

    @Test
    fun sameCycleUpdatesUsageAndFlagsLimitHit() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 99,
            resetAtMs = 1_500_000L,
            hitLimit = false,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 100, resetAtMs = 1_500_000L),
            now,
        )
        assertNull(result.event)
        assertEquals(100, result.state.usedPercent)
        assertTrue(result.state.hitLimit)
    }

    @Test
    fun resetCompletedWhenNewResetAppearsAfterPreviousResetPassed() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 100,
            resetAtMs = 1_000_000L,
            hitLimit = true,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 3, resetAtMs = 2_000_000L),
            nowMs = 1_000_005L,
        )
        val event = result.event
        assertNotNull(event)
        assertEquals(WindowKind.FIVE_HOUR, event!!.kind)
        assertEquals(1_000_000L, event.resetAtMs)
        assertEquals(100, event.usedPercentBefore)
        assertTrue(event.hitLimitBefore)

        assertEquals(3, result.state.usedPercent)
        assertEquals(2_000_000L, result.state.resetAtMs)
        assertEquals(1_000_000L, result.state.notifiedResetAtMs)
        assertFalse(result.state.hitLimit)
        assertTrue(UsageStateMachine.shouldScheduleResetAlarm(result.state, 1_000_005L))
    }

    @Test
    fun sameResetTimestampInPastCountsAsCompleted() {
        val prev = WindowState(
            kind = WindowKind.WEEKLY,
            usedPercent = 60,
            resetAtMs = 1_000_000L,
            hitLimit = false,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.WEEKLY,
            prev,
            WindowObservation(usedPercent = 10, resetAtMs = 1_000_000L),
            nowMs = 1_000_010L,
        )
        assertEquals(1_000_000L, result.event?.resetAtMs)
        assertEquals(1_000_000L, result.state.notifiedResetAtMs)
        assertFalse(UsageStateMachine.shouldScheduleResetAlarm(result.state, 1_000_010L))
    }

    @Test
    fun noDuplicateEventWhenAlreadyNotified() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 3,
            resetAtMs = 1_000_000L,
            notifiedResetAtMs = 1_000_000L,
            hitLimit = false,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 3, resetAtMs = 1_000_000L),
            nowMs = 1_000_010L,
        )
        assertNull(result.event)
        assertEquals(1_000_000L, result.state.resetAtMs)
        assertEquals(1_000_000L, result.state.notifiedResetAtMs)
        assertFalse(UsageStateMachine.shouldScheduleResetAlarm(result.state, 1_000_010L))
    }

    @Test
    fun newCycleAfterNotificationReplacesResetTime() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 3,
            resetAtMs = 1_000_000L,
            notifiedResetAtMs = 1_000_000L,
            hitLimit = true,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 1, resetAtMs = 2_000_000L),
            nowMs = 1_000_010L,
        )
        assertNull(result.event)
        assertEquals(2_000_000L, result.state.resetAtMs)
        assertEquals(1_000_000L, result.state.notifiedResetAtMs)
        assertFalse(result.state.hitLimit)
        assertTrue(UsageStateMachine.shouldScheduleResetAlarm(result.state, 1_000_010L))
    }

    @Test
    fun resetCompletedWhenObservationHasNoResetTime() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 80,
            resetAtMs = 1_000_000L,
            hitLimit = false,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = null, resetAtMs = null),
            nowMs = 1_000_010L,
        )
        assertEquals(1_000_000L, result.event?.resetAtMs)
        assertEquals(80, result.event?.usedPercentBefore)
        assertNull(result.state.resetAtMs)
        assertEquals(1_000_000L, result.state.notifiedResetAtMs)
    }

    @Test
    fun fallbackResetWhenHitLimitClearsWithoutResetTime() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 100,
            resetAtMs = null,
            hitLimit = true,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 20, resetAtMs = null),
            nowMs = now,
        )
        val event = result.event
        assertNotNull(event)
        assertEquals(now, event!!.resetAtMs)
        assertEquals(100, event.usedPercentBefore)
        assertTrue(event.hitLimitBefore)
        assertEquals(now, result.state.notifiedResetAtMs)
        assertFalse(result.state.hitLimit)
    }

    @Test
    fun fallbackResetNotTriggeredWhileStillAtLimit() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 100,
            resetAtMs = null,
            hitLimit = true,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 100, resetAtMs = null),
            nowMs = now,
        )
        assertNull(result.event)
        assertTrue(result.state.hitLimit)
    }

    @Test
    fun resetTimestampWithinToleranceIsSameCycle() {
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 50,
            resetAtMs = 1_500_000L,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 55, resetAtMs = 1_500_000L + UsageStateMachine.TOLERANCE_MS),
            nowMs = now,
        )
        assertNull(result.event)
        assertEquals(1_560_000L, result.state.resetAtMs)
        assertEquals(55, result.state.usedPercent)
    }

    @Test
    fun resetTimestampBeyondToleranceIsTreatedAsCompletedWindow() {
        val prev = WindowState(
            kind = WindowKind.WEEKLY,
            usedPercent = 50,
            resetAtMs = 1_500_000L,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.WEEKLY,
            prev,
            WindowObservation(usedPercent = 5, resetAtMs = 1_500_000L + UsageStateMachine.TOLERANCE_MS + 1),
            nowMs = now,
        )
        assertNotNull(result.event)
        assertEquals(1_500_000L, result.event?.resetAtMs)
        assertEquals(5, result.state.usedPercent)
        assertEquals(1_560_001L, result.state.resetAtMs)
        assertEquals(1_500_000L, result.state.notifiedResetAtMs)
    }

    @Test
    fun shouldNotifyRespectsOnlyWhenLimitHit() {
        val notHit = ResetEvent(WindowKind.FIVE_HOUR, 1L, usedPercentBefore = 42, hitLimitBefore = false)
        val hit = ResetEvent(WindowKind.FIVE_HOUR, 1L, usedPercentBefore = 42, hitLimitBefore = true)
        val full = ResetEvent(WindowKind.WEEKLY, 1L, usedPercentBefore = 100, hitLimitBefore = false)
        val unknown = ResetEvent(WindowKind.WEEKLY, 1L, usedPercentBefore = null, hitLimitBefore = false)

        assertTrue(UsageStateMachine.shouldNotify(notHit, onlyWhenLimitHit = false))
        assertFalse(UsageStateMachine.shouldNotify(notHit, onlyWhenLimitHit = true))
        assertTrue(UsageStateMachine.shouldNotify(hit, onlyWhenLimitHit = true))
        assertTrue(UsageStateMachine.shouldNotify(full, onlyWhenLimitHit = true))
        assertFalse(UsageStateMachine.shouldNotify(unknown, onlyWhenLimitHit = true))
    }

    @Test
    fun zeroUsageRollingResetTimesDoNotRepeatAlerts() {
        for (kind in WindowKind.entries) {
            val firstResetAt = 1_500_000L
            val now = firstResetAt + 5_000L
            val prev = WindowState(
                kind = kind,
                usedPercent = 80,
                resetAtMs = firstResetAt,
                hitLimit = false,
            )

            // First sync after the window resets: alert once for the window that ended.
            val afterReset = UsageStateMachine.reduce(
                kind,
                prev,
                WindowObservation(usedPercent = 0, resetAtMs = now + WINDOW_MS),
                nowMs = now,
            )
            assertEquals(firstResetAt, afterReset.event?.resetAtMs)
            assertNull(afterReset.state.resetAtMs)
            assertFalse(afterReset.state.hasUsage)
            assertFalse(UsageStateMachine.shouldScheduleResetAlarm(afterReset.state, now))

            // While usage stays at 0% the API keeps moving reset_at forward. None of those
            // rolling placeholders may produce reset alerts or schedule an alarm.
            var state = afterReset.state
            var time = now
            repeat(4) {
                time += 900_000L
                val reduction = UsageStateMachine.reduce(
                    kind,
                    state,
                    WindowObservation(usedPercent = 0, resetAtMs = time + WINDOW_MS),
                    nowMs = time,
                )
                assertNull(reduction.event)
                assertNull(reduction.state.resetAtMs)
                assertFalse(reduction.state.hasUsage)
                assertFalse(UsageStateMachine.shouldScheduleResetAlarm(reduction.state, time))
                state = reduction.state
            }

            // First real usage starts the window: no reset event, but a real deadline and alarm.
            val usageStart = time + 60_000L
            val realResetAt = usageStart + WINDOW_MS
            val started = UsageStateMachine.reduce(
                kind,
                state,
                WindowObservation(usedPercent = 3, resetAtMs = realResetAt),
                nowMs = usageStart,
            )
            assertNull(started.event)
            assertEquals(realResetAt, started.state.resetAtMs)
            assertTrue(started.state.hasUsage)
            assertTrue(UsageStateMachine.shouldScheduleResetAlarm(started.state, usageStart))

            // When that window actually resets, alert exactly once again.
            val secondResetTime = realResetAt + 2_000L
            val secondReset = UsageStateMachine.reduce(
                kind,
                started.state,
                WindowObservation(usedPercent = 0, resetAtMs = secondResetTime + WINDOW_MS),
                nowMs = secondResetTime,
            )
            assertEquals(realResetAt, secondReset.event?.resetAtMs)
            assertNull(secondReset.state.resetAtMs)

            val repeatSync = UsageStateMachine.reduce(
                kind,
                secondReset.state,
                WindowObservation(usedPercent = 0, resetAtMs = secondResetTime + 900_000L + WINDOW_MS),
                nowMs = secondResetTime + 900_000L,
            )
            assertNull(repeatSync.event)
            assertNull(repeatSync.state.resetAtMs)
        }
    }

    @Test
    fun alarmNotifiedResetFollowedByZeroUsageDoesNotRepeat() {
        val resetAt = 1_500_000L
        val now = resetAt + 2_000L
        val prev = WindowState(
            kind = WindowKind.FIVE_HOUR,
            usedPercent = 20,
            resetAtMs = resetAt,
            notifiedResetAtMs = resetAt,
        )

        val afterReset = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev,
            WindowObservation(usedPercent = 0, resetAtMs = now + WINDOW_MS),
            nowMs = now,
        )
        assertNull(afterReset.event)
        assertNull(afterReset.state.resetAtMs)
        assertEquals(resetAt, afterReset.state.notifiedResetAtMs)
        assertFalse(afterReset.state.hasUsage)

        val later = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            afterReset.state,
            WindowObservation(usedPercent = 0, resetAtMs = now + 900_000L + WINDOW_MS),
            nowMs = now + 900_000L,
        )
        assertNull(later.event)
        assertNull(later.state.resetAtMs)
    }

    @Test
    fun roundedZeroUsageStillCountsAsAnActiveWindow() {
        val resetAt = 1_500_000L
        val first = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            prev = null,
            observation = WindowObservation(usedPercent = 0, resetAtMs = resetAt, hasUsage = true),
            nowMs = now,
        )
        assertNull(first.event)
        assertEquals(resetAt, first.state.resetAtMs)
        assertEquals(0, first.state.usedPercent)
        assertTrue(first.state.hasUsage)
        assertTrue(UsageStateMachine.shouldScheduleResetAlarm(first.state, now))

        val resetTime = resetAt + 2_000L
        val afterReset = UsageStateMachine.reduce(
            WindowKind.FIVE_HOUR,
            first.state,
            WindowObservation(usedPercent = 0, resetAtMs = resetTime + WINDOW_MS),
            nowMs = resetTime,
        )
        assertEquals(resetAt, afterReset.event?.resetAtMs)
        assertNull(afterReset.state.resetAtMs)
    }

    @Test
    fun rateLimitedObservationMarksHitLimitAndAlertsOnMonthlyReset() {
        val first = UsageStateMachine.reduce(
            kind = WindowKind.MONTHLY,
            prev = null,
            observation = WindowObservation(
                usedPercent = 42,
                resetAtMs = 1_500_000L,
                hasUsage = true,
                limitReached = true,
            ),
            nowMs = now,
        )
        assertNull(first.event)
        assertTrue(first.state.hitLimit)
        assertEquals(42, first.state.usedPercent)

        val resetAt = 1_500_000L
        val afterReset = UsageStateMachine.reduce(
            kind = WindowKind.MONTHLY,
            prev = first.state,
            observation = WindowObservation(
                usedPercent = 0,
                resetAtMs = resetAt + 30 * 24 * 3_600_000L,
                hasUsage = false,
                limitReached = false,
            ),
            nowMs = resetAt + 2_000L,
        )
        val event = afterReset.event
        assertNotNull(event)
        assertEquals(WindowKind.MONTHLY, event!!.kind)
        assertEquals(resetAt, event.resetAtMs)
        assertTrue(event.hitLimitBefore)
        assertNull(afterReset.state.resetAtMs)
        assertFalse(afterReset.state.hitLimit)
    }

    @Test
    fun rateLimitedWindowWithoutResetTimeDoesNotFallbackResetWhileStillLimited() {
        val prev = WindowState(
            kind = WindowKind.MONTHLY,
            usedPercent = 42,
            resetAtMs = null,
            hitLimit = true,
            hasUsage = true,
        )
        val result = UsageStateMachine.reduce(
            WindowKind.MONTHLY,
            prev,
            WindowObservation(
                usedPercent = 42,
                resetAtMs = null,
                hasUsage = true,
                limitReached = true,
            ),
            now,
        )
        assertNull(result.event)
        assertTrue(result.state.hitLimit)
    }

    @Test
    fun groupedWindowsCarryTheirIdAndGroupThroughResetEvents() {
        val previous = WindowState(
            kind = WindowKind.WEEKLY,
            usedPercent = 80,
            resetAtMs = 1_000_000L,
            id = "gemini-weekly",
            groupName = "Gemini Models",
            order = 0,
        )
        val reduction = UsageStateMachine.reduce(
            windowId = "gemini-weekly",
            kind = WindowKind.WEEKLY,
            groupName = "Gemini Models",
            order = 0,
            prev = previous,
            observation = WindowObservation(usedPercent = 3, resetAtMs = 2_000_000L),
            nowMs = 1_000_005L,
        )

        val event = reduction.event
        assertNotNull(event)
        assertEquals("gemini-weekly", event!!.windowId)
        assertEquals("Gemini Models", event.groupName)
        assertEquals("gemini-weekly", reduction.state.id)
        assertEquals("Gemini Models", reduction.state.groupName)
        assertEquals("Gemini Models · Weekly limit", reduction.state.title)
    }

    @Test
    fun shouldScheduleResetAlarmRules() {
        val base = WindowState(kind = WindowKind.FIVE_HOUR, resetAtMs = 2_000_000L)
        assertTrue(UsageStateMachine.shouldScheduleResetAlarm(base, now))
        assertFalse(UsageStateMachine.shouldScheduleResetAlarm(base.copy(resetAtMs = now), now))
        assertFalse(UsageStateMachine.shouldScheduleResetAlarm(base.copy(resetAtMs = now - 1), now))
        assertFalse(UsageStateMachine.shouldScheduleResetAlarm(base.copy(resetAtMs = null), now))
        assertFalse(
            UsageStateMachine.shouldScheduleResetAlarm(base.copy(notifiedResetAtMs = 2_000_000L), now),
        )
        assertTrue(
            UsageStateMachine.shouldScheduleResetAlarm(base.copy(notifiedResetAtMs = 1_000_000L), now),
        )
    }
}
