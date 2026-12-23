package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.OpenCodeGoUsageParser
import com.vizzy.usagereminder.data.UsageParseException
import com.vizzy.usagereminder.data.WindowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OpenCodeGoUsageParserTest {
    private val now = Instant.parse("2026-08-12T10:00:00Z").toEpochMilli()

    private fun payload(
        rolling: String = """{ "status": "ok", "percent": 12, "resetsAt": "2026-08-12T15:09:04.847Z" }""",
        weekly: String = """{ "status": "ok", "percent": 8, "resetsAt": "2026-08-17T00:00:00.847Z" }""",
        monthly: String = """{ "status": "rate-limited", "percent": 100, "resetsAt": "2026-08-19T00:31:53.847Z" }""",
    ): String = """
        {
          "usage": {
            "rolling": $rolling,
            "weekly": $weekly,
            "monthly": $monthly
          }
        }
    """.trimIndent()

    @Test
    fun parsesAllThreeWindows() {
        val parsed = OpenCodeGoUsageParser.parse(payload(), now)

        assertEquals("opencode-go", parsed.planType)
        assertNull(parsed.resetCredits)
        assertEquals(true, parsed.limitReached)

        val fiveHour = parsed.observation(WindowKind.FIVE_HOUR)
        assertNotNull(fiveHour)
        assertEquals(12, fiveHour!!.usedPercent)
        assertEquals(Instant.parse("2026-08-12T15:09:04.847Z").toEpochMilli(), fiveHour.resetAtMs)
        assertTrue(fiveHour.hasUsage)
        assertFalse(fiveHour.limitReached)

        val weekly = parsed.observation(WindowKind.WEEKLY)
        assertNotNull(weekly)
        assertEquals(8, weekly!!.usedPercent)
        assertEquals(Instant.parse("2026-08-17T00:00:00.847Z").toEpochMilli(), weekly.resetAtMs)
        assertFalse(weekly.limitReached)

        val monthly = parsed.observation(WindowKind.MONTHLY)
        assertNotNull(monthly)
        assertEquals(100, monthly!!.usedPercent)
        assertEquals(Instant.parse("2026-08-19T00:31:53.847Z").toEpochMilli(), monthly.resetAtMs)
        assertTrue(monthly.limitReached)
    }

    @Test
    fun rateLimitedStatusMarksLimitReachedEvenBelowHundredPercent() {
        val parsed = OpenCodeGoUsageParser.parse(
            payload(
                rolling = """{ "status": "rate-limited", "percent": 42, "resetsAt": "2026-08-12T15:09:04.847Z" }""",
                monthly = """{ "status": "ok", "percent": 7, "resetsAt": "2026-08-19T00:31:53.847Z" }""",
            ),
            now,
        )

        val rolling = parsed.observation(WindowKind.FIVE_HOUR)!!
        assertEquals(42, rolling.usedPercent)
        assertTrue(rolling.limitReached)
        assertEquals(true, parsed.limitReached)
        assertFalse(parsed.observation(WindowKind.MONTHLY)!!.limitReached)
    }

    @Test
    fun zeroPercentHasNoUsageAndDropsPastResetTimes() {
        val parsed = OpenCodeGoUsageParser.parse(
            payload(
                rolling = """{ "status": "ok", "percent": 0, "resetsAt": "2026-08-12T09:00:00.000Z" }""",
                weekly = """{ "status": "ok", "percent": 0, "resetsAt": "2026-08-17T00:00:00.847Z" }""",
                monthly = """{ "status": "ok", "percent": 7, "resetsAt": "2026-08-19T00:31:53.847Z" }""",
            ),
            now,
        )

        val rolling = parsed.observation(WindowKind.FIVE_HOUR)!!
        assertEquals(0, rolling.usedPercent)
        assertFalse(rolling.hasUsage)
        assertNull(rolling.resetAtMs)

        val weekly = parsed.observation(WindowKind.WEEKLY)!!
        assertFalse(weekly.hasUsage)
        assertEquals(Instant.parse("2026-08-17T00:00:00.847Z").toEpochMilli(), weekly.resetAtMs)
    }

    @Test
    fun roundsFractionalPercentAndAcceptsOffsetTimestamps() {
        val parsed = OpenCodeGoUsageParser.parse(
            payload(
                rolling = """{ "status": "ok", "percent": 12.6, "resetsAt": "2026-08-12T17:09:04.847+02:00" }""",
            ),
            now,
        )

        val rolling = parsed.observation(WindowKind.FIVE_HOUR)!!
        assertEquals(13, rolling.usedPercent)
        assertEquals(Instant.parse("2026-08-12T15:09:04.847Z").toEpochMilli(), rolling.resetAtMs)
    }

    @Test
    fun rejectsMalformedOrPartialPayloads() {
        val invalidBodies = listOf(
            "not json",
            "{}",
            """{ "usage": {} }""",
            payload(weekly = "null"),
            payload(rolling = """{ "status": "ok", "percent": "abc", "resetsAt": "2026-08-12T15:09:04.847Z" }"""),
            payload(rolling = """{ "status": "unknown", "percent": 12, "resetsAt": "2026-08-12T15:09:04.847Z" }"""),
            payload(rolling = """{ "status": "ok", "percent": 101, "resetsAt": "2026-08-12T15:09:04.847Z" }"""),
            payload(rolling = """{ "status": "ok", "percent": 12, "resetsAt": "not-a-timestamp" }"""),
            payload(rolling = """{ "status": "ok", "percent": 12 }"""),
        )
        for (body in invalidBodies) {
            assertThrows(UsageParseException::class.java) {
                OpenCodeGoUsageParser.parse(body, now)
            }
        }
    }
}
