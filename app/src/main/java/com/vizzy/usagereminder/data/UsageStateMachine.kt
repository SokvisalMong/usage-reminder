package com.vizzy.usagereminder.data

import kotlin.math.abs

data class WindowReduction(
    val state: WindowState,
    val event: ResetEvent?,
)

/**
 * Pure state machine that tracks each usage window across syncs and detects when a
 * limit window has rolled over. Kept free of Android dependencies so it can be unit tested.
 */
object UsageStateMachine {
    /** Reset timestamps that drift by less than this are treated as the same window. */
    const val TOLERANCE_MS = 60_000L

    fun reduce(
        kind: WindowKind,
        prev: WindowState?,
        observation: WindowObservation,
        nowMs: Long,
    ): WindowReduction = reduce(
        windowId = prev?.id ?: kind.key,
        kind = kind,
        groupName = prev?.groupName,
        order = prev?.order ?: kind.ordinal,
        prev = prev,
        observation = observation,
        nowMs = nowMs,
    )

    fun reduce(
        windowId: String,
        kind: WindowKind,
        groupName: String?,
        order: Int,
        prev: WindowState?,
        observation: WindowObservation,
        nowMs: Long,
    ): WindowReduction {
        val base = (prev ?: WindowState(kind = kind)).copy(
            kind = kind,
            id = windowId,
            groupName = groupName,
            order = order,
        )
        val prevReset = base.resetAtMs
        val obsReset = observation.resetAtMs
        val obsUsed = observation.usedPercent

        // A window that never registered any usage is still waiting for its first request.
        // The backend reports `reset_at` as "now + full window" on every poll in that state
        // (both 5-hour and weekly windows do this), so the timestamp is a rolling placeholder
        // and must not be treated as a real reset deadline.
        val prevHadUsage = base.hasUsage || base.hitLimit || (base.usedPercent ?: 0) > 0
        val obsHasUsage = observation.hasUsage || (obsUsed ?: 0) > 0
        val obsUnused = obsUsed != null && obsUsed <= 0 && !observation.hasUsage

        val alreadyNotified = prevReset != null && base.notifiedResetAtMs == prevReset
        val sameCycle = prevReset != null && obsReset != null && abs(obsReset - prevReset) <= TOLERANCE_MS
        val prevResetPassed = prevReset != null && prevReset <= nowMs
        // Only a window that actually had usage can complete a reset cycle. Without this,
        // the rolling reset_at of an unused 0% window fires a fresh alert on every sync.
        val explicitReset = prevReset != null && !alreadyNotified && prevHadUsage &&
            (!sameCycle || prevResetPassed)
        val fallbackReset = prevReset == null && base.hitLimit &&
            obsUsed != null && obsUsed < 100 && !observation.limitReached

        if (explicitReset || fallbackReset) {
            val resetAt = if (explicitReset) prevReset else nowMs
            val event = ResetEvent(
                kind = kind,
                resetAtMs = resetAt,
                usedPercentBefore = base.usedPercent,
                hitLimitBefore = base.hitLimit,
                windowId = windowId,
                groupName = groupName,
            )
            val next = WindowState(
                kind = kind,
                usedPercent = obsUsed ?: base.usedPercent,
                resetAtMs = if (obsUnused) null else obsReset,
                notifiedResetAtMs = resetAt,
                hitLimit = !obsUnused && observation.limitReached,
                hasUsage = !obsUnused && obsHasUsage,
                id = windowId,
                groupName = groupName,
                order = order,
            )
            return WindowReduction(next, event)
        }

        if (obsUnused) {
            // Nothing used in this window: drop the placeholder reset time and wait for the
            // first real usage to establish when the window actually ends. This also clears
            // stale rolling state saved by older app versions.
            val next = base.copy(
                usedPercent = 0,
                resetAtMs = null,
                hitLimit = false,
                hasUsage = false,
            )
            return WindowReduction(next, null)
        }

        val newCycle = alreadyNotified &&
            (obsReset == null || abs(obsReset - prevReset) > TOLERANCE_MS)
        val obsHitLimit = observation.limitReached
        val hitLimit = if (newCycle) {
            obsHitLimit
        } else {
            base.hitLimit || obsHitLimit
        }
        val next = base.copy(
            usedPercent = obsUsed ?: base.usedPercent,
            resetAtMs = obsReset ?: base.resetAtMs,
            hitLimit = hitLimit,
            hasUsage = prevHadUsage || obsHasUsage,
        )
        return WindowReduction(next, null)
    }

    fun shouldScheduleResetAlarm(state: WindowState, nowMs: Long): Boolean {
        val resetAt = state.resetAtMs ?: return false
        return resetAt > nowMs && state.notifiedResetAtMs != resetAt
    }

    fun shouldNotify(event: ResetEvent, onlyWhenLimitHit: Boolean): Boolean {
        if (!onlyWhenLimitHit) return true
        return event.hitLimitBefore || (event.usedPercentBefore ?: 0) >= 100
    }
}
