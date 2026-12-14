package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Everything here is made up. */
class GeminiUsageTest {
    @Test
    fun `tokens are read from the answer, thinking counts as output`() {
        val body = """{"candidates":[],"usageMetadata":{"promptTokenCount":1200,"candidatesTokenCount":80,"thoughtsTokenCount":300,"totalTokenCount":1580}}"""
        assertEquals(TokenUsage(1200, 380), usageOf(body))
        assertEquals(TokenUsage(10, 0), usageOf("""{"usageMetadata":{"promptTokenCount":10}}"""))
        assertNull(usageOf("""{"candidates":[]}"""))
        assertNull(usageOf("not json"))
        assertNull(usageOf("""{"usageMetadata":{"candidatesTokenCount":5}}"""))
    }

    @Test
    fun `the quota day changes at midnight Pacific time`() {
        // 2026-12-14 07:59 UTC = 23:59 PST on the 13th; a minute later it is the 14th
        assertEquals(LocalDate.of(2026, 12, 13), quotaDay(Instant.parse("2026-12-14T07:59:00Z")))
        assertEquals(LocalDate.of(2026, 12, 14), quotaDay(Instant.parse("2026-12-14T08:00:00Z")))
        // in summer Pacific time is UTC-7
        assertEquals(LocalDate.of(2026, 7, 1), quotaDay(Instant.parse("2026-07-02T06:59:00Z")))
        assertEquals(LocalDate.of(2026, 7, 2), quotaDay(Instant.parse("2026-07-02T07:00:00Z")))
    }

    @Test
    fun `the reset is right on the days the clocks change`() {
        // spring forward 2026-03-08: that day has 23 hours (08:00 UTC to 07:00 UTC)
        val spring = quotaResetAt(Instant.parse("2026-03-08T12:00:00Z"))
        assertEquals(Instant.parse("2026-03-09T07:00:00Z"), spring)
        assertEquals(Duration.ofHours(23), Duration.between(Instant.parse("2026-03-08T08:00:00Z"), spring))
        // fall back 2026-11-01: that day has 25 hours (07:00 UTC to 08:00 UTC the next day)
        val fall = quotaResetAt(Instant.parse("2026-11-01T12:00:00Z"))
        assertEquals(Instant.parse("2026-11-02T08:00:00Z"), fall)
        assertEquals(Duration.ofHours(25), Duration.between(Instant.parse("2026-11-01T07:00:00Z"), fall))
    }

    private fun row(day: String, model: String, requests: Long, hit: Boolean = false) =
        UsageRow(LocalDate.parse(day), model, requests, if (hit) 1 else 0, requests * 1000, requests * 100, hit, if (hit) 20 else 0)

    @Test
    fun `today and the month are added up per model`() {
        val now = Instant.parse("2026-12-13T20:00:00Z") // 12:00 on the 13th, Pacific
        val rows = listOf(
            row("2026-12-13", "gemini-3.5-flash", 6, hit = true),
            row("2026-12-13", "gemini-3.1-flash-lite", 2),
            row("2026-12-01", "gemini-3.5-flash", 10),
            row("2026-11-30", "gemini-3.5-flash", 99), // last month
        )
        val s = summarizeUsage(rows, now)
        assertEquals(listOf("gemini-3.5-flash", "gemini-3.1-flash-lite"), s.today.map { it.model })
        assertEquals(6L, s.today.first().requests)
        val month = s.month.first { it.model == "gemini-3.5-flash" }
        assertEquals(16L, month.requests)
        assertEquals(16_000L, month.promptTokens)
        assertEquals(1_600L, month.outputTokens)
        assertTrue(month.dailyLimitHit)
        assertEquals(20L, month.dailyLimit)
        assertEquals(Instant.parse("2026-12-14T08:00:00Z"), s.resetAt)
        assertEquals(emptyList(), summarizeUsage(emptyList(), now).today)
    }

    @Test
    fun `an old daily flag does not show as hit today`() {
        val now = Instant.parse("2026-12-13T20:00:00Z")
        val s = summarizeUsage(listOf(row("2026-12-01", "gemini-3.5-flash", 3, hit = true)), now)
        assertTrue(s.today.isEmpty())
        assertEquals(false, s.month.single().dailyLimitHit)
    }

    @Test
    fun `usage older than 400 days is dropped`() {
        assertEquals(LocalDate.of(2025, 11, 8), usageCutoff(Instant.parse("2026-12-13T20:00:00Z")))
    }
}
