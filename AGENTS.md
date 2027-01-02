# Agent guide

Rules and commands for AI coding agents (Claude Code, OpenCode, Copilot…) working in this repo. It holds lasting
decisions as one-line rules; the reasons are in `docs/adr/`. Work in progress is kept outside the repo.

## Subagent Escalation Rules
You are running as the fast primary executor. Delegate to the `pickle-rick-advisor` subagent BEFORE writing code when:
- Designing non-trivial algorithms, state machines, caching, or concurrent/async workflows.
- Touching authentication, permissions, billing, or database migrations.
- You fail to fix a bug or failing test after 2 attempts.

Do NOT call `pickle-rick-advisor` for standard CRUD, UI components, boilerplate, or straightforward refactors. Pass only the relevant file paths, interfaces, and constraints when invoking it.

## What this is

An Android receipt and expense tracker (Kotlin + Jetpack Compose). It's phone only: no server and no account with us.
Distributed as signed APKs on GitHub Releases.

## Lasting decisions

Follow these. Read the ADR before changing code in its area; going against one needs a new ADR, agreed first (Rule 10).

- Data lives on the phone in Room; save, delete and split are decided in `:core` and written in one transaction (ADR 0001).
- Receipts are read with the user's own Gemini key, encrypted with an Android Keystore key and never backed up; Ontario's items prompt stays word for word (ADR 0002).
- Receipt files stay in the gallery as `receipt-<fileId>.jpg|pdf`, are cleaned up after `photoDays` unless kept, and are never backed up; handle files from before a reinstall (ADR 0003).
- Backups are `core/Backup.kt`'s versioned gzipped JSON on the user's Drive (`drive.file`), 7 kept; no key, no receipt files, no rate cache; restore is one transaction (ADR 0004).
- Backups can also be saved to and restored from a file the user picks (`sumslip-backup-YYYY-MM-DD.json.gz`): the same `core/Backup.kt` format and contents as Drive, not encrypted (said after saving), read only from another app's `content://` (`isShareableSource`), at most 10 MiB (50 MiB unzipped), restored in one transaction after a confirmation, never touching Drive's status; the Play listing and `.maestro/restore-from-file.yaml` seed their data this way (ADR 0034, extends 0004).
- Google sign-in uses Play services' authorization API with no secret in the app; never change the applicationId or the release key (ADR 0005).
- Foreign expenses keep their own amount and currency; totals use a home amount from frankfurter.dev, a typed rate or a typed statement amount (ADR 0006).
- Tax region, currency and categories are settings; the time zone is the phone's (ADR 0007).
- Shared and picked files: only `content://` from other apps, checked by `core/ShareRules.kt` in `importUri`; shares arrive through `ShareActivity` (ADR 0008).
- Split rows are `<fileId>~<category slug>`; a part isn't deleted alone; a currency change drops stored line items (ADR 0009).
- Removing a category never changes stored expenses; "Other" can't be removed and new categories go above it (ADR 0010).
- The n8n history was imported once and its bridge is removed; its receipt files were not kept, so receipts from before this app show as "isn't on this phone" (ADR 0011).
- Budgets are one amount per category in the home currency, monthly or yearly (÷ 12 in totals), in ordered budget groups (default Needs, Wants, Savings; every category in one group) with one optional monthly income in meta `budget.income`; edited on the Budget plan page (`BudgetPlanContent`; rules in `core/Budgets.kt`, `core/BudgetPlan.kt`, `core/HouseholdCategories.kt`); backup v4; removing a category deletes its budget (ADR 0024, supersedes 0012).
- The budget review flags a category only when it was over by more than the threshold (meta `budget.reviewThreshold`, 5–50% or off, default 15, backed up) in each of the 3 full months before this one (12 for yearly budgets); a raise is paid for from a category that spent > 0 and < its budget every month, never preselecting savings; applied through `saveBudgetPlans`; Keep, Later and the planner nudge's Not now are phone-only in SharedPreferences `ui`; rules in `core/BudgetReview.kt` (ADR 0029, extends 0024).
- A category's budget can be split into lines (opt-in, `budget_lines`, DB v7, backup v5): its total is the sum of its lines, Yearly if any ordinary line is yearly, a yearly Adjustment counting ÷ 12 in a monthly total, and its `budgets` row is rewritten in the same transaction as every line change; the only Adjustment line comes from the review's Set (`applyBudgetChanges`); a removed category's lines wait unassigned; rules in `core/BudgetLines.kt` (ADR 0030, ADR 0031, supersedes 0024 in part).
- The main screens are two tabs, Home and Planner (the Budget plan page), in a bottom bar with a raised ＋ Add that opens the Add sheet (Scan a receipt, Choose a photo or PDF, Type it in); the bar shows only on the tabs, Back on Planner goes to Home, and each tab's state is kept (`MainTabs.kt`, `AppRoot`); the review threshold is on the Planner (ADR 0032, supersedes 0024 in part).
- Settings is a grouped list of rows with summaries (Reading receipts, Money, Your data, App), each opening its own page (`SettingsPage`, `SettingsListContent`); Budgets aren't in Settings (ADR 0033).
- The Planner is a list you read: a row per category with its budget (categories without one sorted to the bottom of their group), a bar of last full month's spending (yearly: the last 12 full months; with fewer, no bar and "N of 12 months") and its items indented under it; tapping a row opens its sheet, which edits amount, period, group and items and saves only that category, asking before discarding unsaved changes; income is edited from the summary; lines are called items on screen (Break down, Back to one amount); bars come from `core/PlanProgress.kt` (ADR 0036, extends 0024, 0030, 0032).
- One Gemini model, a backed-up setting picked from the key's Flash models, reads fields and line items; this phone's usage is counted per Pacific day in `gemini_usage` (not backed up); a daily limit pauses reading until midnight PT; a missing model leaves receipts waiting (ADR 0014).
- The Gemini default is `gemini-3.5-flash-lite`; `GeminiModels.REPLACED` swaps retired saved models for it in `settingsFromMeta` (ADR 0016).
- A category has an emoji from `CATEGORY_EMOJIS` and an optional one-line hint (≤120) for Gemini, stored on its row, backed up (format v3), and only in the fields request's category description; editing the list keeps them (ADR 0015).
- Shipped on Google Play and GitHub with one applicationId and one release key (Play App Signing uses the existing key; it is also the upload key, only in `Prod`); `release.yml` builds the APK and AAB from one commit; no `READ_MEDIA_IMAGES` or `READ_EXTERNAL_STORAGE` (ADR 0017).
- "Find older receipts" asks for folder access (SAF trees) to Pictures/Expenses and Documents/Expenses; receipts there are listed by name, never copied, only those two folders are read or deleted, a found file's age starts at the grant, and the clean-up decides per name from the newest copy (ADR 0018; supersedes the photo-picker part of ADR 0017).
- The theme (System/Light/Dark, default System) is a phone-only preference in SharedPreferences `ui`, applied with `UiModeManager.setApplicationNightMode`; not in `meta`, not backed up (ADR 0019).
- The app is called Sumslip (launcher label, Play title "Sumslip: Receipt & Expense", privacy page); the applicationId, receipt folders, the Drive folder "Expenses backups" and `Theme.Expenses` keep the old name (ADR 0022, superseding 0020).
- A `v*.*.*` tag also uploads the signed AAB to Google Play's Closed testing track (`alpha`) as a draft, in a separate `play` job after the release job, with the mapping file and `distribution/whatsnew/whatsnew-en-US` (≤500 characters, updated each release); the service account (`PLAY_SERVICE_ACCOUNT_JSON`, in `Prod` and the main-only `Listing` environment) can release only to testing tracks and edit the store listing (ADR 0026), and the owner sends it for review and promotes to production by hand (ADR 0021).
- Donations: `.github/FUNDING.yml` and the support page; the app shows its Support link only when Google Play isn't the installing, initiating or originating package (`showSupportLink` in `core/Support.kt`; Play only), never Play Billing for now (ADR 0023).
- `main` changes only through a pull request with CI's `test-and-build` green (no force-push, no bypass); `v*` tags can't be moved or deleted; the `RELEASE_*` signing secrets live only in the `Prod` environment, open to `v*.*.*` tags (ADR 0013).
- Play listing images are built on CI from made-up data by `distribution/listing/` (`play-listing.yml`, after a merge that changes screenshot references, the launcher icon or the tool) into the `play-listing` artifact; on `main` they replace the one-commit branch `listing-images` (with `SOURCE`), which the README's pictures link to; nothing is committed to `main` (ADR 0025).
- A `v*.*.*` tag's `play-images` job uploads changed listing images from `listing-images` to Play only when the screenshot references and launcher icon match the tag, committed without `changesNotSentForReview` (so they go into review) and with `changesInReviewBehavior=ERROR_IF_IN_REVIEW`, only when the `Prod` variable `PLAY_MANAGED_PUBLISHING` is `on`, so Managed publishing holds them until the owner publishes; it catches up on images `main` didn't upload; never re-run `play` for images (ADR 0026, ADR 0027).
- After `publish` on `main`, `play-listing.yml`'s `upload` job (environment `Listing`, `main` only, the same key and `PLAY_MANAGED_PUBLISHING`) uploads changed images the same way, only when the screenshot references and launcher icon match the latest `v*.*.*` tag; it fails when Play has changes in review and is re-run only on the newest run; `publish` keeps the previous bytes for PNGs differing by ≤ 64 pixels (ADR 0028).
- CI's `release-smoke` runs the `.maestro` flows in 2 parallel shards on separate runners with the same emulator settings; each flow's header has exactly one `smoke-N` tag, checked by `.github/scripts/check-smoke-shards.sh` in `test-and-build`; local runs and the Maestro soak run every flow (ADR 0035).

## Layout

- `core/`: pure Kotlin/JVM, no Android. Split and tax maths (`Split.kt`), save/delete rules
  (`ExpenseRules.kt`), settings and tax regions (`Settings.kt`), category emoji and hints (`CategoryStyles.kt`), the backup format, file limits and the save name (`Backup.kt`),
  receipt file names, linking and the photo clean-up rule (`ReceiptFiles.kt`), which shared URIs may be copied (`ShareRules.kt`), home amounts for foreign expenses (`Fx.kt`), receipt date checks and returns (`ReceiptRead.kt`), Gemini prompts, requests, answer
  parsing, error kinds and the model list (`GeminiRequests.kt`, `GeminiItems.kt`), usage counting and the Pacific quota day (`GeminiUsage.kt`), what the reader does after each failure (`ReadFailure.kt`), the expense model and money formatting (`Expense.kt`, `Money.kt`), tax kinds (`Tax.kt`), the Support link rule (`Support.kt`), budget groups, income and summary (`BudgetPlan.kt`), household starter categories (`HouseholdCategories.kt`), budget review, planner nudge and last-month hint (`BudgetReview.kt`), budget lines (`BudgetLines.kt`), what the Planner's bars compare (`PlanProgress.kt`). Package `io.github.buildinprogresstech.expenses.core`.
- `app/`: the Android app. Package and applicationId `io.github.buildinprogresstech.expenses` (never change it:
  updates and the Google OAuth client depend on it).
- `docs/adr/`: architecture decisions (index in its README).
- `docs/pipeline.md`: how the CI/CD workflows fit together (diagrams, jobs, secrets, manual steps); not on Pages.

## Commands

Needs JDK 21 and the Android SDK (`ANDROID_HOME`). On macOS with Homebrew:

```bash
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"   # adb, emulator (not on PATH otherwise)
./gradlew :core:test        # fast unit tests, run after every change in core/
./gradlew assembleDebug     # build the app
./gradlew test              # all JVM tests (core, and app tests on Robolectric: repository, migrations)
./gradlew verifyRoborazziDebug    # compares the screens with app/src/test/screenshots/ (references are recorded on CI, not on a Mac)
```

On Windows (PowerShell), `JAVA_HOME` and `ANDROID_HOME` are user environment variables and the wrapper is `.\gradlew.bat`:

```powershell
.\gradlew.bat :core:test
.\gradlew.bat test assembleDebug --continue    # --continue: still runs everything after the failures below
```

- Every test in `MigrationTest` fails on Windows: Room's `MigrationTestHelper` compares the database name with
  the full Windows path and stops before it tests anything. Any other failure is real. Don't change, skip or work around
  these tests (Rule 3); CI runs them on Linux, so for a database change wait for `test-and-build` before calling it done.
- Leave the Maestro flows to CI when no emulator is set up.
- Put commands the user should run in a `shell` block, not `powershell` (OpenChamber shows its Run button only on
  `bash`, `sh`, `shell` and `zsh`), and write them so they work in PowerShell and Command Prompt.

## UI

The theme is `ExpenseTheme` (`Theme.kt`). New or changed screens are a stateless `XContent(state, callbacks)`
(the `XScreen(app)` wrapper only collects state and launches work), with made-up data in `app/src/debug`
(`SampleData.kt`, debug builds only). Add the content to `Gallery` in `Previews.kt`: it feeds the `@Preview`s
and `ScreenshotTest`, which compares each screen with a PNG in `app/src/test/screenshots/` (`verifyRoborazziDebug`, run by CI).
The references must be recorded on Linux (fonts differ from macOS): after a screen changes on purpose, run the
"Record screenshots" workflow and copy its `screenshot-references` artifact into that folder (replace its contents, so PNGs of removed screens go). Don't commit PNGs
recorded on a Mac. Convert the older `app: ExpenseApp` screens when they're next touched.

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
9. Keep changes small and the build green: `./gradlew test assembleDebug` before committing (`test` includes `:core:test`; on Windows only `MigrationTest` may fail, see Commands). Work on a branch and merge through a pull request once CI's `test-and-build` passes; pushes to `main` are refused.
10. **Decisions have ADRs.** A new lasting decision gets an ADR in `docs/adr/` and a line in Lasting decisions, in the same commit. A change that goes against one needs a new ADR that supersedes it, agreed with the user first; never edit an accepted ADR except to mark it superseded.
11. **The pipeline has a map.** A change under `.github/workflows/`, `.github/actions/` or `.github/scripts/` updates `docs/pipeline.md` (diagrams, job table, secrets, manual steps) in the same PR; if nothing there changes, say "docs/pipeline.md: no change needed" in the PR description.

## Roadmap

1. ~~Repo, `:core` with the ported rules and tests, CI~~
2. ~~Room database (expenses, budgets, items cache) + migration tests; app reads/writes it via `:core`~~
3. ~~Gemini on the phone (receipt fields + line items), key in the Keystore, MockWebServer tests~~
4. ~~Settings and first run: Gemini key, categories, tax region, currency~~
5. ~~Preview-first UI: shared theme, made-up sample data, `@Preview`s, Roborazzi PNGs~~
   (`Gallery` has the plain-data pieces and `RegionContent`; the other `app: ExpenseApp` screens are converted when next touched)
6. ~~Drive backup (`drive.file`, daily WorkManager job, keep the 7 newest) and restore, round-trip tests~~
   (tried on a real phone with a Google account: connect, first backup and restore all work)
7. ~~Travel: foreign currencies converted to home (frankfurter.dev rates), the phone's time zone as a currency hint, split by share for foreign receipts~~
8. ~~Tax region "Other region" with a name and its own rates~~ (name saved in meta, `TaxRegion.canadian` decides the Canadian prompt legend; tried on an emulator with `.maestro/other-region.yaml`)
9. ~~Remove the n8n bridge (`Api.kt`, `LegacyImport.kt`, `importLegacy`, the "Old n8n backend" Settings section)~~
   (the app deletes `config.json` and `cacheDir/receipts` on every start, and `expenses.json` once `legacy_imported_at` is set)
10. ~~Release signing + tagged GitHub Release with the APK and its SHA-256~~
   (`release.yml` on a `vX.Y.Z` tag, signing from the `RELEASE_*` secrets in the `Prod` environment; released from v0.2.0 on (see GitHub Releases), so the workflow has run on several tags; R8 is on since 2026-12-08 (`app/proguard-rules.pro`); CI builds the release APK (R8) on every push, and release.yml attaches `mapping.txt`; a `play` job in release.yml uploads the AAB to Play's Closed testing track as a draft (ADR 0021); a release APK signed with the debug key passed all 4 Maestro flows on an emulator, but Gemini, Drive and rate calls were not run on it; the `release-smoke` CI job signs the R8 APK with a throwaway key and runs the Maestro flows on an emulator)
12. ~~Budgets: set monthly budgets per category in Settings, with an "Edit budgets" link on the dashboard~~ (build before step 9, so its tests can set budgets through `saveBudgets`)
11. More tests. Done: Compose tests (setup screen, Backups incl. restore and disconnect), Maestro flows in `.maestro/`, Gemini evaluation of fields and line items (`eval/`, incl. JPY, THB and VND receipts), screenshots compared with references recorded on CI by the manual "Record screenshots" workflow; `SetupContent` and `BackupEditorContent` are stateless with their own tests (`BackupEditorTest` still drives the wired `BackupEditor` against a fake Drive, for the backup and restore logic). Both are in `Gallery`.
13. Budget plan: groups, income, yearly amounts, household categories (ADR 0024)
14. ~~Budget review: over-budget suggestions, rebalancing, threshold, planner nudge (ADR 0029)~~
15. ~~Budget lines: split a category into lines (ADR 0030)~~
16. ~~Bottom bar and a shorter Settings (ADR 0032, ADR 0033)~~
17. ~~Backup file: save and restore without Google Drive (ADR 0034)~~

The detailed plans are in Project Knowledge → Plans (one per step).

## Maestro flows

`.maestro/*.yaml` drive the debug app on an emulator (`brew install mobile-dev-inc/tap/maestro`). Never run them on a real phone: each starts with `clearState`, which wipes the app's data.

Start an emulator first if none is running (`emulator -list-avds` lists them; this Mac has `expenses-test`):

```bash
emulator -avd <name> -no-snapshot-save &
adb wait-for-device   # then wait until `adb shell getprop sys.boot_completed` prints 1
```

```bash
adb push core/src/test/resources/backup-v5-seed.json.gz /sdcard/Download/sumslip-backup-test.json.gz   # for restore-from-file.yaml
./gradlew installDebug && maestro --device emulator-5554 test .maestro
```

Each flow's header has one shard tag (`smoke-1` or `smoke-2`) that picks which `release-smoke` shard runs it; `test-and-build` fails without it. Put a new flow in the shard with less total time (see the JUnit times in `maestro-output-*`).

"Maestro soak" (Actions tab, manual; `maestro-soak.yml`) runs the suite `repeats` × `shards` times on CI emulators and tabulates failures per flow in the job summary. Use it to check a flaky flow instead of local loops. CI never retries a failed flow: a failure is fixed in the flow or the app.

## Play listing images

`play-listing.yml` builds the Play listing images (five screenshots, icon, feature graphic) from made-up data on a CI
emulator after a merge to `main` that changes the screenshot references, the launcher icon or `distribution/listing/**`.
On `main` they replace the one-commit branch `listing-images`, which the README's pictures link to. Never edit or
protect that branch (ADR 0025).

To run it locally, on an emulator only (it refuses a real phone and wipes the app's data):

```bash
./gradlew installDebug && distribution/listing/make-listing.sh   # [apk] [out-dir]; default out dir distribution/listing/out/
```

The Maestro flows are in `distribution/listing/flows/` (outside `.maestro/`); when a label in the app changes, fix them there.
After fixing a flow, merge: `upload` sends the changed images when the screens match the last release tag, otherwise the next tag's `play-images` does. If `upload` fails because changes are in review, re-run it after the review, and only on the newest run.

## Gemini evaluation

`eval/receipts/` holds made-up receipt images with their expected answers (drawn by `eval/make_receipts.py`).
`:core:evalGemini` reads them with the app's own requests and parsers through the real Gemini API (fields, and line items from each `*.items.json`, read as Ontario) and lists wrong values.
It is not part of `test` or CI (it needs a key and costs a few calls). The key comes from the environment, never the repo:

```bash
. ./.envrc   # exports GEMINI_API_KEY; .envrc is git-ignored
./gradlew :core:evalGemini                            # the default model
GEMINI_MODEL=gemini-3.1-flash-lite ./gradlew :core:evalGemini   # another one
```
