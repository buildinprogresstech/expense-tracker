# 0014. The Gemini model is a setting; this phone's usage is counted

- Status: Accepted
- Date: 2026-12-13

## Context
Receipts were read with two fixed models (a light one for the fields, a stronger one for the line items). Google retires
and adds models, and a retired one answers 404, which the app treated as a refused receipt. Google's limits (per minute,
per day, tokens) depend on the user's Google project and billing tier and are not in the API, so the app can't show them,
but it can show what this phone used. A daily limit also made the reader retry all day with growing delays.

An eval on 2026-12-13 (8 field receipts and 4 item lists, two runs each way) scored the light and the stronger model the same
on both jobs, so there is no accuracy reason to keep two models.

## Decision
- One model reads both the fields and the line items. It is the setting `setting.geminiModel` (default `GeminiModels.DEFAULT`),
  a normal setting, so it is in backups. Only names matching `gemini-…` are kept (the name goes into the request URL).
- It is picked in Settings → "Gemini API key", under the key editor, from the Flash models that the key's `models.list`
  returns (`pickableModels` in `core`; Pro models are left out). Offline, the list is the saved model and the default.
  It is not part of first-run setup. The picker is one composable, so a later edition can hide it.
- A 404 / `NOT_FOUND` is `GeminiFailure.Model`: receipts wait, like for a bad key, with a message to choose another model.
- A 429 is `GeminiFailure.Quota(daily, retryAfter, limit)`, read from the error's `QuotaFailure` and `RetryInfo` details
  (a `quotaId` containing `PerDay` is the daily limit). A per-minute limit is retried as before. A daily limit sets a flag for
  today and that model and schedules `ResumeWorker` for midnight Pacific plus 5 minutes (not expedited: expedited work can't be
  delayed). While the flag is set the reader makes no calls. Choosing another model, or the day changing, lifts it.
- Usage is counted in the Room table `gemini_usage(day, model, requests, limited, promptTokens, outputTokens, dailyLimitHit,
  dailyLimit)`, one row per Pacific day and model (Google's quota day), added to with one upsert so two reads can't lose each
  other's counts. Every HTTP answer to `generateContent` counts as a request; tokens are counted from 200s only (thinking
  tokens as output). Rows older than 400 days are deleted. The table is **not** in backups (it describes this phone, like the rate cache).
- Settings shows today's and this month's counts per model, the daily limit when it was hit, and a link to
  `https://aistudio.google.com/rate-limit`. No dollar estimate: prices are not in the API and change.
- Rate-limit and network failures no longer count towards setting a receipt aside; only garbled answers do (`badAnswers`).

## Alternatives considered
- A fixed list of models in `core`: goes stale and needs a release when Google changes it.
- A table of documented RPM/TPM/RPD per model: not in the API, differs by project and tier, changes over time.
- Usage as `meta` keys: they would be backed up by default and counts could not be added atomically.

## Consequences
- Database version 4 (`Migration(3, 4)`, `app/schemas/…/4.json`).
- A restored backup can carry a model that has since been retired; it hits the 404 path above and the user picks another.
- The Pacific day comes from the phone's clock; a wrong clock shifts counts by a day.
- Usage covers this phone only; the limits apply to the whole Google project.
