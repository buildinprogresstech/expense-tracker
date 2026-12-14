package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Google's daily limits reset at midnight Pacific time. */
val QUOTA_ZONE: ZoneId = ZoneId.of("America/Los_Angeles")

private val usageJson = Json { ignoreUnknownKeys = true }

/** What one answer cost: [prompt] tokens in (what the per-minute token limit counts), [output] tokens out, thinking included (billed as output). */
data class TokenUsage(val prompt: Long, val output: Long)

/** Reads `usageMetadata` from a generateContent answer; null when it isn't there. */
fun usageOf(body: String): TokenUsage? {
    val meta = runCatching { usageJson.parseToJsonElement(body).jsonObject["usageMetadata"] as? JsonObject }.getOrNull() ?: return null
    fun n(k: String) = (meta[k] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.takeIf { it >= 0 }
    val prompt = n("promptTokenCount") ?: return null
    return TokenUsage(prompt, (n("candidatesTokenCount") ?: 0) + (n("thoughtsTokenCount") ?: 0))
}

/** The day Google counts [at] in. */
fun quotaDay(at: Instant): LocalDate = at.atZone(QUOTA_ZONE).toLocalDate()

/** When the quota day of [at] ends. Counted from the start of the next day, so 23- and 25-hour days come out right. */
fun quotaResetAt(at: Instant): Instant = quotaDay(at).plusDays(1).atStartOfDay(QUOTA_ZONE).toInstant()

/** One model's use on one quota day. [dailyLimitHit]: Gemini said the daily limit was reached. */
data class UsageRow(
    val day: LocalDate,
    val model: String,
    val requests: Long,
    val limited: Long,
    val promptTokens: Long,
    val outputTokens: Long,
    val dailyLimitHit: Boolean = false,
    /** The daily request limit Google named when it was hit; 0 = it didn't say. */
    val dailyLimit: Long = 0,
)

/** [today] and [month] (the calendar month of the quota day) per model, busiest first; [resetAt] ends today's quota day. */
data class UsageSummary(val today: List<UsageRow>, val month: List<UsageRow>, val resetAt: Instant)

fun summarizeUsage(rows: List<UsageRow>, now: Instant): UsageSummary {
    val today = quotaDay(now)
    val inMonth = rows.filter { it.day.year == today.year && it.day.month == today.month && it.day <= today }
    val month = inMonth.groupBy { it.model }.map { (model, list) ->
        UsageRow(
            today, model, list.sumOf { it.requests }, list.sumOf { it.limited },
            list.sumOf { it.promptTokens }, list.sumOf { it.outputTokens }, list.any { it.dailyLimitHit && it.day == today },
            list.filter { it.day == today }.maxOfOrNull { it.dailyLimit } ?: 0,
        )
    }.sortedByDescending { it.requests }
    return UsageSummary(rows.filter { it.day == today }.sortedByDescending { it.requests }, month, quotaResetAt(now))
}

/** Usage rows from before this day are deleted. */
fun usageCutoff(now: Instant, keepDays: Int = 400): LocalDate = quotaDay(now).minusDays(keepDays.toLong())
