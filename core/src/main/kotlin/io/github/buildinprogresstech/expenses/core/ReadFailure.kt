package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.Instant

/** A receipt whose answers come back cut off or garbled this many times is set aside. */
const val MAX_BAD_ANSWERS = 3

/** How long after the quota day changes reading starts again, so the first call doesn't land on the old day. */
val RESUME_MARGIN: Duration = Duration.ofMinutes(5)

/** What to do with a receipt after a garbled answer: [badAnswers] is how many came back before this one. */
fun setAsideAfterBadAnswer(badAnswers: Int): Boolean = badAnswers + 1 >= MAX_BAD_ANSWERS

/** When reading starts again after a daily limit hit at [now]: just after midnight Pacific. */
fun resumeAfterDailyLimit(now: Instant): Instant = quotaResetAt(now).plus(RESUME_MARGIN)

/** What the reader does next when Gemini refused or couldn't serve a receipt. */
sealed interface FailureStep {
    /** Receipts wait for the user to fix the key or pick another model; saving Settings starts reading again. */
    data object WaitForUser : FailureStep

    /** Try again later with growing delays (per-minute limit, overloaded server); the receipt stays queued. */
    data object RetryLater : FailureStep

    /** Gemini refused this receipt: set it aside so it doesn't block the rest. */
    data object SetAside : FailureStep

    /** The daily limit is reached: make no more calls until [resumeAt]; [limit] is the number Google named, if any. */
    data class PauseUntil(val resumeAt: Instant, val limit: Long?) : FailureStep
}

fun stepAfterFailure(failure: GeminiFailure, now: Instant): FailureStep = when (failure) {
    is GeminiFailure.Key, is GeminiFailure.Model -> FailureStep.WaitForUser
    is GeminiFailure.Quota -> if (failure.daily) FailureStep.PauseUntil(resumeAfterDailyLimit(now), failure.limit) else FailureStep.RetryLater
    is GeminiFailure.Later -> FailureStep.RetryLater
    is GeminiFailure.Refused -> FailureStep.SetAside
}
