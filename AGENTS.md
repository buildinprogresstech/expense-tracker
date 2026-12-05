# Agent guide

Rules and commands for AI coding agents (Claude Code, OpenCode, Copilot…) working in this repo.

## Subagent Escalation Rules
You are running as the fast primary executor. Delegate to the `pickle-rick-advisor` subagent BEFORE writing code when:
- Designing non-trivial algorithms, state machines, caching, or concurrent/async workflows.
- Touching authentication, permissions, billing, or database migrations.
- You fail to fix a bug or failing test after 2 attempts.

Do NOT call `pickle-rick-advisor` for standard CRUD, UI components, boilerplate, or straightforward refactors. Pass only the relevant file paths, interfaces, and constraints when invoking it.

## What this is

An Android receipt and expense tracker (Kotlin + Jetpack Compose). The goal is a phone-only app:
data in an on-device database, receipts read with the user's own Gemini API key, a daily backup file in
the user's Google Drive (restore on a new phone). Distributed as signed APKs on GitHub Releases.

**Current state:** expenses, budgets, categories and receipts' line items live in a Room database on the
phone (`Database.kt`, `ExpenseRepo` in `Expenses.kt`); save, delete and split go through `:core` and are written
in one transaction. Scanned receipts are read on the phone with the user's own Gemini key (`ReceiptReader.kt`,
`ReadWorker` in `Queue.kt`): the fields when scanned, line items on request; the photo or PDF is saved in
the phone's gallery (`Pictures/Expenses`, PDFs in `Documents/Expenses`) as `receipt-<fileId>.jpg|pdf`. Receipt
files are never backed up: `Photos.kt` has the `ReceiptStore` interface (`GalleryStore` on the phone,
`FolderReceiptStore` in tests), the clean-up (`PhotoCleaner`, `PhotoCleanupWorker`: photos older than the
`photoDays` setting, default 30, except kept ones; `core/ReceiptFiles.kt` decides which) and the Receipts screen
is `ReceiptsUi.kt`. After a reinstall Android no longer counts old files as the app's: they're visible only with
photo access or a picked folder, and deleting them needs Android's confirmation. The key is encrypted with an Android Keystore key (`KeystoreSecret` in `Gemini.kt`).
Tax region (Canadian provinces and territories, or custom rates), currency and categories are settings in
the database (`AppSettings` and `TaxRegions` in `core/Settings.kt`); new installs get a first-run setup
(`SettingsUi.kt`). Backups: `core/Backup.kt` is the file format (gzipped JSON with its own version; no Gemini
key, no receipt photos), its checks and the keep-7 rule; `Backups.kt` has `BackupRunner` (snapshot, upload,
trim, restore in one transaction), the `BackupTarget` interface and the daily `BackupWorker`. The Google Drive
target is written (`DriveBackupTarget.kt`, Drive REST with `drive.file`, tested against MockWebServer) connected through Google Play services' authorization API (`DriveAuth.kt`, no secret in the app; needs an Android OAuth client for the signing key's SHA-1). Settings → Backups (`BackupEditor` in `SettingsUi.kt`, also on the first-run welcome step) connects, backs up now, restores and disconnects. Transitional: on first run the old n8n backend's history is copied in once (`importLegacy`), and receipts logged
before this app read them are still fetched from n8n to view or split (`Api.kt` / `Config.serverUrl`). Nothing
is sent to n8n. `:core` holds the rules, covered by tests.

## Layout

- `core/`: pure Kotlin/JVM, no Android. Split and tax maths (`Split.kt`), save/delete rules
  (`ExpenseRules.kt`), settings and tax regions (`Settings.kt`), the backup format (`Backup.kt`),
  receipt file names, linking and the photo clean-up rule (`ReceiptFiles.kt`), receipt date checks and returns (`ReceiptRead.kt`), Gemini prompts, requests, answer
  parsing and error kinds (`GeminiRequests.kt`, `GeminiItems.kt`), the expense model and money formatting (`Expense.kt`, `Money.kt`), tax kinds (`Tax.kt`), the old backend's data format and import
  (`LegacyImport.kt`). Package `io.github.buildinprogresstech.expenses.core`.
- `app/`: the Android app. Package and applicationId `io.github.buildinprogresstech.expenses` (never change it:
  updates and the Google OAuth client depend on it).

## Commands

Needs JDK 21 and the Android SDK (`ANDROID_HOME`). On macOS with Homebrew:

```bash
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
./gradlew :core:test        # fast unit tests, run after every change in core/
./gradlew assembleDebug     # build the app
./gradlew test              # all JVM tests (core, and app tests on Robolectric: repository, migrations)
./gradlew recordRoborazziDebug   # draws the screens to PNGs in app/build/outputs/roborazzi/
```

## UI

The theme is `ExpenseTheme` (`Theme.kt`). New or changed screens are a stateless `XContent(state, callbacks)`
(the `XScreen(app)` wrapper only collects state and launches work), with made-up data in `app/src/debug`
(`SampleData.kt`, debug builds only). Add the content to `Gallery` in `Previews.kt`: it feeds the `@Preview`s
and `ScreenshotTest`, which records PNGs (recorded, not compared: fonts differ between macOS and Linux; CI uploads
them as the `screenshots` artifact). Convert the older `app: ExpenseApp` screens when they're next touched.

## Database changes

Room exports each version's schema to `app/schemas/` (committed). To change the database: bump `version` in
`AppDatabase`, add a `Migration` to `AppDatabase.MIGRATIONS`, commit the new schema file, bump `latest` in
`MigrationTest` and add a test that fills the old version with made-up rows and checks they survive. CI fails
when a committed schema file changes, which means the database changed without a new version.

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
8. **Region-specific values are settings, not constants**: tax rates (`TaxRegion`), currency, time zone (the
   phone's), categories. Pass them in as parameters in `core/`. Ontario's items prompt must stay word for word
   the n8n one (`items-prompt-ontario.txt`).
9. Keep changes small and the build green: `./gradlew test assembleDebug` before committing (`test` includes `:core:test`).

## Lasting decisions

- Foreign expenses keep their own amount and currency. Totals use a home amount from rates fetched from frankfurter.dev (blended central-bank reference rates, not ECB only; only currency codes and dates are sent), a rate the user typed, or a statement amount the user typed. The rates cache (`fx_rates`) is not backed up; backup format 2 carries each expense's home amount, rate and source.

## Roadmap

1. ~~Repo, `:core` with the ported rules and tests, CI~~
2. ~~Room database (expenses, budgets, items cache) + migration tests; app reads/writes it via `:core`~~
3. ~~Gemini on the phone (receipt fields + line items), key in the Keystore, MockWebServer tests~~
4. ~~Settings and first run: Gemini key, categories, tax region, currency~~
5. ~~Preview-first UI: shared theme, made-up sample data, `@Preview`s, Roborazzi PNGs~~
   (`Gallery` has the plain-data pieces and `RegionContent`; the other `app: ExpenseApp` screens are converted when next touched)
6. ~~Drive backup (`drive.file`, daily WorkManager job, keep the 7 newest) and restore, round-trip tests~~
   (tried on a real phone with a Google account: connect and first backup work; restore on a real phone not yet tried)
7. ~~Travel: foreign currencies converted to home (frankfurter.dev rates), the phone's time zone as a currency hint, split by share for foreign receipts~~
8. ~~Tax region "Other region" with a name and its own rates~~ (name saved in meta, `TaxRegion.canadian` decides the Canadian prompt legend; tried on an emulator with `.maestro/other-region.yaml`)
9. Remove the n8n bridge (`Api.kt`, `LegacyImport.kt`, `importLegacy`, the "Old n8n backend" Settings section)
10. ~~Release signing + tagged GitHub Release with the APK and its SHA-256~~
   (`release.yml` on a `vX.Y.Z` tag, signing from the `RELEASE_*` secrets; v0.2.0 released and installed on a phone; the workflow hasn't run on a second tag yet; R8 is off and there is no release smoke test)
11. More tests. Done: Compose tests (setup screen, Backups incl. restore and disconnect), Maestro flows in `.maestro/`, Gemini evaluation of fields and line items (`eval/`). Left: synthetic JPY/THB/VND receipts, screenshot verification (needs step 5)

The detailed plans are in Project Knowledge → Plans ("Roadmap" and one per step). Keep this list and that plan in step: tick a step in both when it's done.

## Maestro flows

`.maestro/*.yaml` drive the debug app on an emulator (`brew install mobile-dev-inc/tap/maestro`). Never run them on a real phone: each starts with `clearState`, which wipes the app's data.

```bash
./gradlew installDebug && maestro --device emulator-5554 test .maestro
```

## Gemini evaluation

`eval/receipts/` holds made-up receipt images with their expected answers (drawn by `eval/make_receipts.py`).
`:core:evalGemini` reads them with the app's own requests and parsers through the real Gemini API (fields, and line items from each `*.items.json`, read as Ontario) and lists wrong values.
It is not part of `test` or CI (it needs a key and costs a few calls). The key comes from the environment, never the repo:

```bash
. ./.envrc   # exports GEMINI_API_KEY; .envrc is git-ignored
./gradlew :core:evalGemini
```
