package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the reader does after each kind of failure. Everything here is made up. */
class ReadFailureTest {
    private val now = Instant.parse("2026-12-13T20:00:00Z") // 12:00 on the 13th, Pacific

    @Test
    fun `a receipt is set aside on the third garbled answer, not before`() {
        assertFalse(setAsideAfterBadAnswer(0))
        assertFalse(setAsideAfterBadAnswer(1))
        assertTrue(setAsideAfterBadAnswer(2))
    }

    @Test
    fun `a bad key or a missing model waits for the user`() {
        assertEquals(FailureStep.WaitForUser, stepAfterFailure(GeminiFailure.Key("bad key"), now))
        assertEquals(FailureStep.WaitForUser, stepAfterFailure(GeminiFailure.Model("gone"), now))
    }

    @Test
    fun `overload and a per-minute limit are retried, a refusal sets the receipt aside`() {
        assertEquals(FailureStep.RetryLater, stepAfterFailure(GeminiFailure.Later("busy"), now))
        assertEquals(FailureStep.RetryLater, stepAfterFailure(GeminiFailure.Quota("slow down", daily = false), now))
        assertEquals(FailureStep.SetAside, stepAfterFailure(GeminiFailure.Refused("too big"), now))
    }

    @Test
    fun `a daily limit pauses until five minutes after midnight Pacific and keeps the limit`() {
        val step = stepAfterFailure(GeminiFailure.Quota("daily", daily = true, limit = 20), now)
        assertEquals(FailureStep.PauseUntil(Instant.parse("2026-12-14T08:05:00Z"), 20L), step)
        assertEquals(Duration.ofHours(12).plusMinutes(5), Duration.between(now, resumeAfterDailyLimit(now)))
    }

    @Test
    fun `the pause is right on the day the clocks change`() {
        // 2026-03-08 has 23 hours: midnight on the 9th is 07:00 UTC
        assertEquals(Instant.parse("2026-03-09T07:05:00Z"), resumeAfterDailyLimit(Instant.parse("2026-03-08T12:00:00Z")))
    }
}
