package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.ClaudeUsageParser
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

class ClaudeUsageParserTest {
    private val now = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli()
    private val fiveHourReset = Instant.parse("2026-12-18T14:30:00Z").toEpochMilli()
    private val weeklyReset = Instant.parse("2026-12-25T09:00:00Z").toEpochMilli()

    @Test
    fun parsesSharedFiveHourAndWeeklyWindows() {
        val body = """
            {
              "five_hour": { "utilization": 16.4, "resets_at": "2026-12-18T14:30:00Z" },
              "seven_day": { "utilization": 75.6, "resets_at": "2026-12-25T09:00:00Z" }
            }
        """.trimIndent()

        val parsed = ClaudeUsageParser.parse(body, now)

        assertNull(parsed.planType)
        assertNull(parsed.resetCredits)
        assertEquals(false, parsed.limitReached)

        val fiveHour = parsed.observation(WindowKind.FIVE_HOUR)
        assertNotNull(fiveHour)
        assertEquals(16, fiveHour!!.usedPercent)
        assertEquals(fiveHourReset, fiveHour.resetAtMs)
        assertTrue(fiveHour.hasUsage)
        assertFalse(fiveHour.limitReached)

        val weekly = parsed.observation(WindowKind.WEEKLY)
        assertNotNull(weekly)
        assertEquals(76, weekly!!.usedPercent)
        assertEquals(weeklyReset, weekly.resetAtMs)
        assertTrue(weekly.hasUsage)
        assertFalse(weekly.limitReached)
    }

    @Test
    fun marksLimitReachedAtHundredPercent() {
        val body = """
            {
              "five_hour": { "utilization": 100, "resets_at": "2026-12-18T14:30:00Z" },
              "seven_day": { "utilization": 42, "resets_at": "2026-12-25T09:21:00Z" }
            }
        """.trimIndent()

        val parsed = ClaudeUsageParser.parse(body, now)

        assertTrue(parsed.observation(WindowKind.FIVE_HOUR)!!.limitReached)
        assertFalse(parsed.observation(WindowKind.WEEKLY)!!.limitReached)
        assertEquals(true, parsed.limitReached)
    }

    @Test
    fun clampsRoundsAndKeepsTinyFractionalUsage() {
        val body = """
            {
              "five_hour": { "utilization": 0.4, "resets_at": "2026-12-18T14:30:00Z" },
              "seven_day": { "utilization": 150 }
            }
        """.trimIndent()

        val parsed = ClaudeUsageParser.parse(body, now)

        val fiveHour = parsed.observation(WindowKind.FIVE_HOUR)!!
        assertEquals(0, fiveHour.usedPercent)
        assertTrue(fiveHour.hasUsage)
        assertFalse(fiveHour.limitReached)

        val weekly = parsed.observation(WindowKind.WEEKLY)!!
        assertEquals(100, weekly.usedPercent)
        assertTrue(weekly.limitReached)
        assertNull(weekly.resetAtMs)
    }

    @Test
    fun fallsBackToLimitsArrayWhenLegacyBucketsAreMissing() {
        val body = """
            {
              "five_hour": null,
              "seven_day": null,
              "limits": [
                {
                  "kind": "session",
                  "percent": 42,
                  "resets_at": "2026-12-18T14:30:00Z",
                  "scope": null,
                  "is_active": true
                },
                {
                  "kind": "weekly_scoped",
                  "percent": 99,
                  "resets_at": "2026-12-25T09:00:00Z",
                  "scope": { "model": { "display_name": "Fable" } }
                },
                {
                  "kind": "weekly_all",
                  "percent": 63,
                  "resets_at": "2026-12-25T09:00:00Z",
                  "scope": null,
                  "is_active": false
                }
              ]
            }
        """.trimIndent()

        val parsed = ClaudeUsageParser.parse(body, now)

        assertEquals(42, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
        assertEquals(fiveHourReset, parsed.observation(WindowKind.FIVE_HOUR)?.resetAtMs)
        // Inactive shared rows still carry real utilization; scoped rows are not account-wide.
        assertEquals(63, parsed.observation(WindowKind.WEEKLY)?.usedPercent)
        assertEquals(weeklyReset, parsed.observation(WindowKind.WEEKLY)?.resetAtMs)
    }

    @Test
    fun legacyBucketsTakePrecedenceOverLimitsArray() {
        val body = """
            {
              "five_hour": { "utilization": 7, "resets_at": "2026-12-18T14:30:00Z" },
              "limits": [
                { "kind": "session", "percent": 42, "resets_at": "2026-12-18T14:30:00Z" }
              ]
            }
        """.trimIndent()

        val parsed = ClaudeUsageParser.parse(body, now)

        assertEquals(7, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
        assertNull(parsed.observation(WindowKind.WEEKLY))
    }

    @Test
    fun dropsPastAndUnparseableResetTimes() {
        val body = """
            {
              "five_hour": { "utilization": 10, "resets_at": "2026-12-18T09:00:00Z" },
              "seven_day": { "utilization": 20, "resets_at": "not-a-timestamp" }
            }
        """.trimIndent()

        val parsed = ClaudeUsageParser.parse(body, now)

        assertNull(parsed.observation(WindowKind.FIVE_HOUR)?.resetAtMs)
        assertNull(parsed.observation(WindowKind.WEEKLY)?.resetAtMs)
        assertEquals(10, parsed.observation(WindowKind.FIVE_HOUR)?.usedPercent)
    }

    @Test
    fun handlesEmptyAndMissingPayloads() {
        val empty = ClaudeUsageParser.parse("{}", now)
        assertTrue(empty.windows.isEmpty())
        assertEquals(false, empty.limitReached)

        val nulls = ClaudeUsageParser.parse(
            """
                {
                  "five_hour": null,
                  "seven_day": null,
                  "limits": null
                }
            """.trimIndent(),
            now,
        )
        assertTrue(nulls.windows.isEmpty())
    }

    @Test
    fun rejectsInvalidJson() {
        assertThrows(UsageParseException::class.java) {
            ClaudeUsageParser.parse("not json", now)
        }
    }

    @Test
    fun formatsClaudeProfilePlans() {
        fun plan(type: String, tier: String): String? = ClaudeUsageParser.profilePlan(
            """
                {
                  "organization": {
                    "organization_type": "$type",
                    "rate_limit_tier": "$tier"
                  }
                }
            """.trimIndent(),
        )

        assertEquals("Max 20x", plan("claude_max", "default_claude_max_20x"))
        assertEquals("Max 5x", plan("claude_max", "default_claude_max_5x"))
        assertEquals("Team 5x", plan("claude_team", "default_claude_max_5x"))
        assertEquals("Max 5x", plan("constructor", "default_claude_max_5x"))
        assertEquals("Max", plan("claude_max", "unrecognised"))
        assertEquals("Pro", plan("claude_pro", "default"))
        assertEquals("Enterprise", plan("claude_enterprise", "default_claude_zero"))
        assertNull(plan("constructor", "default"))
        assertNull(ClaudeUsageParser.profilePlan("""{"uuid":"no-organization"}"""))
        assertNull(ClaudeUsageParser.profilePlan("not json"))
    }
}
