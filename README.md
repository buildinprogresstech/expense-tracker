# Expense Tracker

An Android app for receipts and expenses: photograph a receipt, have it read automatically, see spending by
category and month against budgets, and split one receipt across categories item by item.

**Status: early development.** The plan:

- Everything stays on your phone (on-device database).
- Receipts are read with **your own** Google Gemini API key.
- A daily backup file goes to **your own** Google Drive, and can be restored on a new phone.
- No server and no account with us.

## Building

Requirements: JDK 21 and the Android SDK.

```bash
./gradlew test            # all JVM tests (core and app)
./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

## Project layout

| Module | What |
|---|---|
| `core/` | Pure Kotlin rules: split and tax maths, save/delete checks, settings and tax regions, exchange rates, backup format, receipt files and clean-up, receipt dates, share URI checks, Gemini requests and parsing, the old backend's import. Unit tested. |
| `app/` | The Android app (Jetpack Compose). |

Contributors and AI agents: see [AGENTS.md](AGENTS.md). Design decisions: [docs/adr](docs/adr/). Privacy: [privacy policy](docs/privacy.md) (published at <https://buildinprogresstech.github.io/expense-tracker/privacy>).

## License

GPL-3.0, see [LICENSE](LICENSE).
