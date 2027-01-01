# Expense Tracker

An Android app for receipts and expenses: photograph or share a receipt, have it read automatically, see
spending by category and month against budgets, and split one receipt across categories item by item.

- **Everything stays on your phone** in an on-device database. No server and no account with us.
- **Receipts are read with your own Google Gemini API key.** It's stored encrypted on the phone and never backed up.
- **Optional daily backup to your own Google Drive**, which can be restored on a new phone. The app can only
  see the files it creates there.
- Budgets per category in groups (Needs, Wants, Savings or your own), monthly or yearly, with your income and what's left to save, foreign currencies converted to your home currency, sales tax by region, and your own
  categories.
- **Budget review:** suggests a realistic budget when a category is over three months running, and where the
  money can come from.
- **Budget lines:** split a budget into lines (monthly or yearly), like your household spreadsheet.

<p align="center">
  <img src="https://github.com/buildinprogresstech/expense-tracker/raw/listing-images/screenshot-1.png" width="260" alt="Dashboard: this month's spending against income, with budgets grouped into Needs and Wants">
  <img src="https://github.com/buildinprogresstech/expense-tracker/raw/listing-images/screenshot-4.png" width="260" alt="Budget plan: monthly income, a plan summary by group and an amount per category">
  <img src="https://github.com/buildinprogresstech/expense-tracker/raw/listing-images/screenshot-5.png" width="260" alt="Dashboard in the dark theme">
</p>

## Install

Requires Android 12 or later. Download the APK from the latest
[GitHub Release](https://github.com/buildinprogresstech/expense-tracker/releases/latest) and open it on your phone.
Each release lists the APK's SHA-256 so you can check the download:

```bash
shasum -a 256 expenses-*.apk
```

On first start the app asks for a [Gemini API key](#gemini-api-key), your tax region, currency and categories.

## Join the test

Sumslip is in a closed test on Google Play. Use the Google account your phone's Play Store uses:

1. Join the [sumslip-testers group](https://groups.google.com/g/sumslip-testers).
2. Open the [testing page](https://play.google.com/apps/testing/io.github.buildinprogresstech.expenses) and tap **Become a tester**.
3. Install it from Google Play. Please stay in the test for at least 14 days.

More in the [tester guide](https://buildinprogress.ca/expense-tracker/testers). Feedback: email support@buildinprogress.ca, or open an [issue](https://github.com/buildinprogresstech/expense-tracker/issues/new/choose).

## Gemini API key

The app reads receipts with Google's Gemini, using a key you create. The key belongs to you, so any cost and
usage limits are between you and Google. For most people the free tier is enough.

1. Go to [Google AI Studio → API keys](https://aistudio.google.com/apikey) and sign in with a Google account.
2. Accept the terms if this is your first time.
3. Tap **Create API key**. If AI Studio asks for a Google Cloud project, pick one or let it make a new one.
4. Copy the key.
5. In the app, paste it on the first-run screen or later in **Settings → Gemini API key**. The app checks it and
   lists the Flash models your key can use.

Good to know:

- The key is stored encrypted on your phone. It is never included in backups and never sent anywhere except
  to Google with your requests. After a restore or on a new phone, paste it again.
- **Limits.** Google sets the requests-per-minute and per-day limits for your key's project and billing tier.
  See them at [AI Studio → Rate limits](https://aistudio.google.com/rate-limit). When the daily limit is
  reached, the app stops reading receipts until midnight Pacific time and then picks up where it left off.
  **Settings → Gemini API key** shows how many requests this phone has made today.
- **Free tier vs paid.** On the free tier, Google may use what you send (your receipt images) to improve its
  products, as described in the [Gemini API terms](https://ai.google.dev/gemini-api/terms). If you don't want
  that, turn on billing for the key's project in AI Studio. You then pay per request.
- **To revoke a key**, delete it in AI Studio and paste a new one in the app.

## Privacy

The app sends receipt images only to Gemini with your key, gets exchange rates from frankfurter.dev, and saves
backups to your Drive if you connect it. Full policy: <https://buildinprogress.ca/expense-tracker/privacy>.

## Building

Requirements: JDK 21 and the Android SDK.

```bash
./gradlew test            # all JVM tests (core and app)
./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

How CI tests, releases and uploads to Google Play: [docs/pipeline.md](docs/pipeline.md).

### Building your own copy

Everything works in your own build except Drive backup. Google ties the Drive sign-in to this app's
applicationId and release signing key. To get backups working in your build:

1. Change `applicationId` in `app/build.gradle.kts` if you'll publish it, so it can't clash with this app.
2. In a Google Cloud project, enable the Google Drive API, set up the OAuth consent screen with the
   `drive.file` scope, and create an **Android** OAuth client with your applicationId and your signing key's
   SHA-1 (`keytool -list -v -keystore <your.jks>`).

No client secret goes in the app, and no billing is needed. Gemini doesn't use the Cloud project: each user
brings their own key.

## Project layout

| Module | What |
|---|---|
| `core/` | Pure Kotlin rules: split and tax maths, save/delete checks, settings and tax regions, budgets, exchange rates, backup format, receipt files and clean-up, receipt dates, share URI checks, Gemini requests, parsing and usage. Unit tested. |
| `app/` | The Android app (Jetpack Compose, Room, WorkManager). |

Contributors and AI agents: see [AGENTS.md](AGENTS.md). Design decisions: [docs/adr](docs/adr/).
Questions or problems: open an issue or write to support@buildinprogress.ca.

## Support

Sumslip is free and has no ads. If it helps you, you can [support its development](https://buildinprogress.ca/expense-tracker/support).

## License

GPL-3.0, see [LICENSE](LICENSE).
