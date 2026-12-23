package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.CodexUsageParser
import com.vizzy.usagereminder.data.WindowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexUsageParserTest {
    private val now = 1_900_000_000_000L

    @Test
    fun parsesFullPayload() {
        val body = """
            {
              "plan_type": " Plus ",
              "rate_limit": {
                "allowed": true,
                "limit_reached": false,
                "primary_window": {
                  "used_percent": 4.4,
                  "limit_window_seconds": 17940,
                  "reset_after_seconds": 3000,
                  "reset_at": 1900003600
                },
                "secondary_window": {
                  "used_percent": 61.6,
                  "limit_window_seconds": 604740,
                  "reset_at": 1900600000
                }
              },
              "rate_limit_reset_credits": { "available_count": 2 }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertEquals("plus", parsed.planType)
        assertEquals(2, parsed.resetCredits)
        assertEquals(false, parsed.limitReached)

        val fiveHour = parsed.observation(WindowKind.FIVE_HOUR)
        assertNotNull(fiveHour)
        assertEquals(4, fiveHour!!.usedPercent)
        assertEquals(1_900_003_600_000L, fiveHour.resetAtMs)

        val weekly = parsed.observation(WindowKind.WEEKLY)
        assertNotNull(weekly)
        assertEquals(62, weekly!!.usedPercent)
        assertEquals(1_900_600_000_000L, weekly.resetAtMs)
    }

    @Test
    fun classifiesByWindowLengthNotSlotOrder() {
        val body = """
            {
              "rate_limit": {
                "primary_window": { "used_percent": 100, "limit_window_seconds": 604800, "reset_at": 1900600000 },
                "secondary_window": { "used_percent": 17, "limit_window_seconds": 18000, "reset_at": 1900003600 }
              }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertEquals(100, parsed.observation(WindowKind.WEEKLY)?.usedPercent)
        assertEquals(1_900_600_000_000L, parsed.observation(WindowKind.WEEKLY)?.resetAtMs)
        assertEquals(17, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
        assertEquals(1_900_003_600_000L, parsed.observation(WindowKind.FIVE_HOUR)?.resetAtMs)
    }

    @Test
    fun fallsBackToSlotWhenWindowLengthMissing() {
        val body = """
            {
              "rate_limit": {
                "primary_window": { "used_percent": 12, "reset_after_seconds": 60 },
                "secondary_window": { "used_percent": 34, "reset_after_seconds": 120 }
              }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertEquals(12, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
        assertEquals(now + 60_000L, parsed.observation(WindowKind.FIVE_HOUR)?.resetAtMs)
        assertEquals(34, parsed.observation(WindowKind.WEEKLY)?.usedPercent)
        assertEquals(now + 120_000L, parsed.observation(WindowKind.WEEKLY)?.resetAtMs)
    }

    @Test
    fun supportsResetAtInMillisecondsAndIgnoresResetAfter() {
        val body = """
            {
              "rate_limit": {
                "primary_window": {
                  "used_percent": 5,
                  "reset_at": 1900000100000,
                  "reset_after_seconds": 999
                }
              }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertEquals(1_900_000_100_000L, parsed.observation(WindowKind.FIVE_HOUR)?.resetAtMs)
    }

    @Test
    fun dropsResetTimesInThePast() {
        val body = """
            {
              "rate_limit": {
                "primary_window": { "used_percent": 5, "reset_at": 1899999000 },
                "secondary_window": { "used_percent": 6, "reset_after_seconds": -10 }
              }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertNull(parsed.observation(WindowKind.FIVE_HOUR)?.resetAtMs)
        assertNull(parsed.observation(WindowKind.WEEKLY)?.resetAtMs)
        assertEquals(5, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
    }

    @Test
    fun clampsAndRoundsPercentages() {
        val body = """
            {
              "rate_limit": {
                "primary_window": { "used_percent": 150, "reset_at": 1900003600 },
                "secondary_window": { "used_percent": "55.6", "limit_window_seconds": 604800 }
              }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertEquals(100, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
        assertEquals(56, parsed.observation(WindowKind.WEEKLY)?.usedPercent)
    }

    @Test
    fun handlesMissingAndNullFields() {
        val empty = CodexUsageParser.parse("{}", now)
        assertNull(empty.planType)
        assertNull(empty.resetCredits)
        assertNull(empty.limitReached)
        assertTrue(empty.windows.isEmpty())

        val body = """
            {
              "rate_limit": null,
              "rate_limit_reset_credits": { "available_count": 0 },
              "plan_type": null
            }
        """.trimIndent()
        val parsed = CodexUsageParser.parse(body, now)
        assertEquals(0, parsed.resetCredits)
        assertNull(parsed.planType)
        assertTrue(parsed.windows.isEmpty())
    }

    @Test
    fun marksZeroUsageAsUnusedButKeepsTinyFractionalUsage() {
        val unusedBody = """
            {
              "rate_limit": {
                "primary_window": {
                  "used_percent": 0,
                  "limit_window_seconds": 18000,
                  "reset_after_seconds": 18000,
                  "reset_at": 1900001800
                }
              }
            }
        """.trimIndent()
        val unused = CodexUsageParser.parse(unusedBody, now).observation(WindowKind.FIVE_HOUR)
        assertNotNull(unused)
        assertEquals(0, unused!!.usedPercent)
        assertEquals(false, unused.hasUsage)

        val tinyBody = """
            {
              "rate_limit": {
                "primary_window": {
                  "used_percent": 0.4,
                  "limit_window_seconds": 18000,
                  "reset_at": 1900001800
                }
              }
            }
        """.trimIndent()
        val tiny = CodexUsageParser.parse(tinyBody, now).observation(WindowKind.FIVE_HOUR)
        assertNotNull(tiny)
        assertEquals(0, tiny!!.usedPercent)
        assertEquals(true, tiny.hasUsage)
    }

    @Test
    fun ignoresNullWindows() {
        val body = """
            {
              "rate_limit": {
                "primary_window": null,
                "secondary_window": { "used_percent": 20, "limit_window_seconds": 604800, "reset_at": 1900600000 }
              }
            }
        """.trimIndent()

        val parsed = CodexUsageParser.parse(body, now)

        assertNull(parsed.observation(WindowKind.FIVE_HOUR))
        assertEquals(20, parsed.observation(WindowKind.WEEKLY)?.usedPercent)
    }
}
