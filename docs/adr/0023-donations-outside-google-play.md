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
  opens the support page. The row is shown only when `showSupportLink(installing, initiating, originating)` in
  `core/Support.kt` is true: it is hidden when any of the three install-source packages is Google Play
  (`com.android.vending`, `com.google.android.gms`, `com.google.android.vending`). Unknown sources (adb, a file
  manager, none) show it.
- The install source is read at runtime with `getInstallSourceInfo(packageName)` (inside `runCatching`), so one build
  serves the APK and the AAB. No build flavor.
- The rule covers Google Play only.
- The app holds one URL, the support page, so the payment options can change without a release.
- No Play Billing, for now. Liberapay is not offered yet; it can be added to the page and `FUNDING.yml` later.

## Alternatives considered
- Play Billing "tips" for Play users. Rejected for now: 15% fee, a billing library, Play Console products and more
  to maintain. It can be added later through a new ADR.
- A build flavor without the link for Play. Rejected: it splits `release.yml` and doubles CI work (ADR 0017).
- Showing the link in the Play build too. Rejected: risks a Payments policy rejection.

## Consequences
- The Play build shows no support row or support page link. It still links "Source code on GitHub"; that repo shows a
  Sponsor button and a README Support section. We judge this acceptable: it is an open-source link, not a payment
  made from within the app. Play users can also find the website.
- Only Google Play is covered. Other stores (Galaxy Store, AppGallery, Amazon) would need their own decision.
- In-place updates follow the install source. Checked on an emulator with `adb install -i`: an install with
  `com.google.android.packageinstaller` showed the row; a `-r -i com.android.vending` install over it changed
  `installerPackageName` to `com.android.vending` and hid it. adb only simulates the installer; the reverse (Play
  then a GitHub APK over it) follows from the installer changing to the package installer and is not tried.
- No new permission, no database, backup or settings change.
