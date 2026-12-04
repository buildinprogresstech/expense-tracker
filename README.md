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
./gradlew :core:test      # unit tests
./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

## Project layout

| Module | What |
|---|---|
| `core/` | Pure Kotlin rules: split and tax maths, save/delete checks, receipt dates, Gemini parsing. Unit tested. |
| `app/` | The Android app (Jetpack Compose). |

Contributors and AI agents: see [AGENTS.md](AGENTS.md).

## License

GPL-3.0, see [LICENSE](LICENSE).
