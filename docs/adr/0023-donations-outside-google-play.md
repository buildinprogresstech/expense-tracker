# 0023. Donations are offered outside Google Play only

- Status: Accepted
- Date: 2026-12-28

## Context
Sumslip is free. The owner wants to let people support it. Google Play's Payments policy requires Play Billing for
payments to the developer made from within an app; the exemption is for charity donations, which this is not. A
donate link inside the Play build risks a rejected update. The GitHub APK has no such rule. The APK and the AAB are
built in one Gradle run from one commit (ADR 0017).

## Decision
- The repo has `.github/FUNDING.yml` (GitHub Sponsors and PayPal) and a support page, `docs/support.md`, at
  https://buildinprogress.ca/expense-tracker/support. The README links it.
- Settings → About shows the version, links to the source and the privacy page, and a "Support Sumslip ♥" row that
  opens the support page. The row is shown only when `showSupportLink(installer)` in `core/Support.kt` is true: it
  is hidden when the installer is `com.android.vending`. An unknown installer (adb, a file manager, none) shows it.
- The installer is read at runtime with `getInstallSourceInfo(packageName).installingPackageName` (inside
  `runCatching`), so one build serves the APK and the AAB. No build flavor.
- The app holds one URL, the support page, so the payment options can change without a release.
- No Play Billing, for now. Liberapay is not offered yet; it can be added to the page and `FUNDING.yml` later.

## Alternatives considered
- Play Billing "tips" for Play users. Rejected for now: 15% fee, a billing library, Play Console products and more
  to maintain. It can be added later through a new ADR.
- A build flavor without the link for Play. Rejected: it splits `release.yml` and doubles CI work (ADR 0017).
- Showing the link in the Play build too. Rejected: risks a Payments policy rejection.

## Consequences
- Play users see no donate link anywhere in the app. They can still use the website or GitHub.
- An app installed from Play and later overwritten with the GitHub APK shows the link, which is fine.
- No new permission, no database, backup or settings change.
