# Agent guide

Rules and commands for AI coding agents (Claude Code, OpenCode, Copilot…) working in this repo.

## What this is

An Android receipt and expense tracker (Kotlin + Jetpack Compose). The goal is a phone-only app:
data in an on-device database, receipts read with the user's own Gemini API key, a daily backup file in
the user's Google Drive (restore on a new phone). Distributed as signed APKs on GitHub Releases.

**Current state (transitional):** `:app` is the original UI and still talks to a webhook backend through
`Api.kt` / `Config.serverUrl`. That code goes away as storage moves to Room and Gemini is called from the
phone. `:core` holds the rules, ported from the old backend and covered by tests.

## Layout

- `core/`: pure Kotlin/JVM, no Android. Split and tax maths (`Split.kt`), save/delete rules
  (`ExpenseRules.kt`), receipt date checks and returns (`ReceiptRead.kt`), Gemini answer parsing
  (`GeminiItems.kt`). Package `io.github.buildinprogresstech.expenses.core`.
- `app/`: the Android app. Package and applicationId `io.github.buildinprogresstech.expenses` (never change it:
  updates and the Google OAuth client depend on it). It was renamed from `io.github.adwong36.expenses`
  when the repo moved to the buildinprogresstech account; installs of the old ID don't update to this one.

## Commands

Needs JDK 21 and the Android SDK (`ANDROID_HOME`). On macOS with Homebrew:

```bash
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
./gradlew :core:test        # fast unit tests, run after every change in core/
./gradlew assembleDebug     # build the app
./gradlew test              # all JVM tests
```

## Rules

1. **Logic goes in `:core` with tests.** Anything that decides money, dates, categories or what gets
   saved or deleted is a pure function in `core/` with unit tests. The UI only calls it.
2. **Port first, refactor later.** When moving behaviour from the old backend, first match it exactly
   (the existing tests describe it), then change it in a separate commit.
3. **Never weaken, skip or delete a test just to make it pass.** If a test looks wrong, say why and ask.
   A change in behaviour updates the test in the same commit, with the reason in the message.
4. **Check that new tests can fail.** After adding tests for a rule, break the rule on purpose once and
   confirm a test goes red, then restore it.
5. **Synthetic data only.** Test receipts, names, amounts and API responses are made up. Never commit real
   receipts, real Gemini/Drive responses from real receipts, API keys, signing keys or personal details.
6. **No secrets in the repo.** Keys live in the Android Keystore on the device, signing keys in CI
   secrets. `.gitignore` covers `*.jks`, `*.keystore`, `keystore.properties`, `.env`.
7. **UI tests run on an emulator, never on someone's real phone.**
8. **Region-specific values are settings, not constants**: tax rates (Ontario HST 13 % / GST 5 % for
   now), currency, time zone, categories. Pass them in as parameters in `core/`.
9. Keep changes small and the build green: `./gradlew :core:test assembleDebug` before committing.

## Roadmap

1. ~~Repo, `:core` with the ported rules and tests, CI~~
2. Room database (expenses, budgets, items cache) + migration tests; app reads/writes it via `:core`
3. Gemini on the phone (receipt fields + line items), key in the Keystore, MockWebServer tests
4. Settings and first run: Gemini key, categories, tax region, currency
5. Drive backup (`drive.file`, daily WorkManager job, keep the 7 newest) and restore, round-trip tests
6. Release signing + tagged GitHub Release with the APK and its SHA-256
7. Compose UI tests (Robolectric), Maestro flows on an emulator, Gemini evaluation on synthetic receipts
