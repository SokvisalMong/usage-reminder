package com.vizzy.usagereminder

import com.vizzy.usagereminder.data.AntigravityUsageParser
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

class AntigravityUsageParserTest {
    private val now = Instant.parse("2026-12-23T17:14:28Z").toEpochMilli()
    private val geminiWeeklyReset = Instant.parse("2026-12-30T09:11:06Z").toEpochMilli()
    private val geminiFiveHourReset = Instant.parse("2026-12-23T21:47:06Z").toEpochMilli()

    private val sample = """
        ERROR: logging before google.Init: I1224 00:14:28.625414       1 server_zerog.go:64] Initialized Android local timezone to Asia/Phnom_Penh
        {"conversation_id":"","status":"SUCCESS","response":"Gemini Models\tWeekly Limit Remaining\t97%\t2026-12-30T09:11:06Z\nGemini Models\tFive Hour Limit Remaining\t88%\t2026-12-23T21:47:06Z\nClaude and GPT models\tWeekly Limit Remaining\t100%\t\nClaude and GPT models\tFive Hour Limit Remaining\t100%\t\n","duration_seconds":0,"num_turns":0,"usage":{"input_tokens":0,"output_tokens":0,"thinking_tokens":0,"cache_read_tokens":0,"total_tokens":0},"command":{"name":"usage","data":{"description":"Within each group, models share a weekly limit and a 5-hour limit.","groups":[{"name":"Gemini Models","description":"Models within this group: Gemini Neon, Gemini Carbon, Gemini Helium, Gemini Hydrogen, Orchestrator (Neon), Orchestrator (Carbon)","buckets":[{"id":"gemini-weekly","name":"Weekly Limit Remaining","description":"You have used some of your weekly limit, it will fully refresh in 6 days, 15 hours.","window":"weekly","remaining_fraction":0.9665852189064026,"reset_time":"2026-12-30T09:11:06Z"},{"id":"gemini-5h","name":"Five Hour Limit Remaining","description":"You have used some of your 5-hour limit, it will fully refresh in 4 hours, 32 minutes.","window":"5h","remaining_fraction":0.8828716278076172,"reset_time":"2026-12-23T21:47:06Z"}]},{"name":"Claude and GPT models","description":"Models within this group: Claude Opus 5.5, Claude Sonnet 5.5","buckets":[{"id":"3p-weekly","name":"Weekly Limit Remaining","window":"weekly","remaining_fraction":1},{"id":"3p-5h","name":"Five Hour Limit Remaining","window":"5h","remaining_fraction":1}]}]}}}
    """.trimIndent()

    @Test
    fun parsesGroupedAntigravityWindowsAndIgnoresLogPreamble() {
        val parsed = AntigravityUsageParser.parse(sample, now)

        assertNull(parsed.planType)
        assertNull(parsed.resetCredits)
        assertEquals(false, parsed.limitReached)
        assertEquals(
            listOf("gemini-5h", "gemini-weekly", "3p-5h", "3p-weekly"),
            parsed.windows.keys.toList(),
        )

        val geminiWeekly = parsed.windows["gemini-weekly"]
        assertNotNull(geminiWeekly)
        assertEquals(WindowKind.WEEKLY, geminiWeekly!!.kind)
        assertEquals("Gemini Models", geminiWeekly.groupName)
        assertEquals(1, geminiWeekly.order)
        assertEquals(3, geminiWeekly.observation.usedPercent)
        assertEquals(geminiWeeklyReset, geminiWeekly.observation.resetAtMs)
        assertTrue(geminiWeekly.observation.hasUsage)
        assertFalse(geminiWeekly.observation.limitReached)

        val gemini5h = parsed.windows["gemini-5h"]!!
        assertEquals(WindowKind.FIVE_HOUR, gemini5h.kind)
        assertEquals("Gemini Models", gemini5h.groupName)
        assertEquals(0, gemini5h.order)
        assertEquals(12, gemini5h.observation.usedPercent)
        assertEquals(geminiFiveHourReset, gemini5h.observation.resetAtMs)
        assertTrue(gemini5h.observation.hasUsage)

        val thirdPartyWeekly = parsed.windows["3p-weekly"]!!
        assertEquals(WindowKind.WEEKLY, thirdPartyWeekly.kind)
        assertEquals("Claude and GPT models", thirdPartyWeekly.groupName)
        assertEquals(3, thirdPartyWeekly.order)
        assertEquals(0, thirdPartyWeekly.observation.usedPercent)
        assertNull(thirdPartyWeekly.observation.resetAtMs)
        assertFalse(thirdPartyWeekly.observation.hasUsage)

        val thirdParty5h = parsed.windows["3p-5h"]!!
        assertEquals(WindowKind.FIVE_HOUR, thirdParty5h.kind)
        assertEquals("Claude and GPT models", thirdParty5h.groupName)
        assertEquals(2, thirdParty5h.order)
        assertEquals(0, thirdParty5h.observation.usedPercent)
        assertNull(thirdParty5h.observation.resetAtMs)
        assertFalse(thirdParty5h.observation.hasUsage)
    }

    @Test
    fun supportsPlansWithOnlyWeeklyBuckets() {
        val body = """
            {
              "status": "SUCCESS",
              "command": {
                "name": "usage",
                "data": {
                  "groups": [
                    {
                      "name": "Gemini Models",
                      "buckets": [
                        { "id": "gemini-weekly", "window": "weekly", "remaining_fraction": 0.5 }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = AntigravityUsageParser.parse(body, now)

        assertEquals(setOf("gemini-weekly"), parsed.windows.keys)
        assertEquals(50, parsed.windows["gemini-weekly"]!!.observation.usedPercent)
    }

    @Test
    fun handlesLimitReachedTinyUsageAndClampsFractions() {
        val body = """
            {
              "status": "SUCCESS",
              "command": {
                "name": "usage",
                "data": {
                  "groups": [
                    {
                      "name": "Gemini Models",
                      "buckets": [
                        { "id": "tiny", "window": "5h", "remaining_fraction": 0.999 },
                        { "id": "exhausted", "window": "5h", "remaining_fraction": 0 },
                        { "id": "overfull", "window": "weekly", "remaining_fraction": 1.4 }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = AntigravityUsageParser.parse(body, now)

        val tiny = parsed.windows["tiny"]!!.observation
        assertEquals(0, tiny.usedPercent)
        assertTrue(tiny.hasUsage)
        assertFalse(tiny.limitReached)

        val exhausted = parsed.windows["exhausted"]!!.observation
        assertEquals(100, exhausted.usedPercent)
        assertTrue(exhausted.hasUsage)
        assertTrue(exhausted.limitReached)

        val overfull = parsed.windows["overfull"]!!.observation
        assertEquals(0, overfull.usedPercent)
        assertFalse(overfull.hasUsage)
        assertTrue(parsed.limitReached == true)
    }

    @Test
    fun skipsDisabledUnsupportedAndUnusableBuckets() {
        val body = """
            {
              "status": "SUCCESS",
              "command": {
                "name": "usage",
                "data": {
                  "groups": [
                    {
                      "name": "Gemini Models",
                      "buckets": [
                        { "id": "disabled", "window": "weekly", "remaining_fraction": 0.2, "disabled": true },
                        { "id": "unknown-window", "window": "yearly", "remaining_fraction": 0.2 },
                        { "id": "no-fraction", "window": "weekly", "remaining_amount": 0 },
                        { "id": "valid", "window": "weekly", "remaining_fraction": 0.8 }
                      ]
                    },
                    { "name": "Empty Group", "buckets": [] }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = AntigravityUsageParser.parse(body, now)

        assertEquals(setOf("valid"), parsed.windows.keys)
    }

    @Test
    fun dropsPastAndInvalidResetTimes() {
        val body = """
            {
              "status": "SUCCESS",
              "command": {
                "name": "usage",
                "data": {
                  "groups": [
                    {
                      "name": "Gemini Models",
                      "buckets": [
                        { "id": "past", "window": "weekly", "remaining_fraction": 0.5, "reset_time": "2026-12-20T00:00:00Z" },
                        { "id": "invalid", "window": "5h", "remaining_fraction": 0.5, "reset_time": "not-a-date" }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = AntigravityUsageParser.parse(body, now)

        assertNull(parsed.windows["past"]!!.observation.resetAtMs)
        assertNull(parsed.windows["invalid"]!!.observation.resetAtMs)
    }

    @Test
    fun rejectsInvalidAndUnusablePayloads() {
        val invalidBodies = listOf(
            "",
            "not json",
            "{}",
            """{"status":"ERROR","command":{"name":"usage","data":{"groups":[]}}}""",
            """{"status":"SUCCESS","command":{"name":"models","data":{"groups":[]}}}""",
            """{"status":"SUCCESS","command":{"name":"usage","data":{}}}""",
            """{"status":"SUCCESS","command":{"name":"usage","data":{"groups":[]}}}""",
            """{"status":"SUCCESS","command":{"name":"usage","data":{"groups":[{"name":"Gemini Models","buckets":[{"id":"missing-fraction","window":"weekly"}]}]}}}""",
        )

        for (body in invalidBodies) {
            assertThrows(UsageParseException::class.java) {
                AntigravityUsageParser.parse(body, now)
            }
        }
    }
}
