# 0017. Distributed on Google Play and GitHub; Play App Signing with the existing release key

- Status: Accepted; superseded in part by ADR 0018 (Find older receipts)
- Date: 2026-12-26

## Context
The app is shipped as signed APKs on GitHub Releases (ADR 0013). It is also going on Google Play. Updates and the
Drive OAuth client depend on the applicationId and the release key (ADR 0005: the client is registered with the
release key's SHA-1 `0d896ba9b9ddfc89ca7696bb48a39dc7feadf09d`). Play's Photo and Video Permissions policy only
allows broad photo access (`READ_MEDIA_IMAGES`) when it is the app's core purpose; "Find older receipts" (ADR 0003)
used it only to see receipt photos saved before a reinstall.

## Decision
- One applicationId and one release key on both channels, so a Play install and a GitHub install update each other
  and Drive sign-in keeps working. Play App Signing is set up with "Use existing app signing key" (exported with
  Google's PEPK tool); Google never generates the key. The upload key is the same key and lives only in the `Prod`
  environment (ADR 0013).
- A personal Play developer account. A closed test (at least 12 testers opted in for 14 days) comes before
  production.
- One release build for both channels, no product flavours. `release.yml` builds the APK and the AAB from the same
  commit with the same signing and version.
- `READ_MEDIA_IMAGES` and `READ_EXTERNAL_STORAGE` are removed for both channels. "Find older receipts" uses the
  system photo picker (multi-select): `matchPickedReceipts` in `core/ReceiptFiles.kt` matches the picked files by
  their `receipt-<fileId>` name, and the app copies each match back into the gallery. PDFs keep the folder picker.
  This still satisfies ADR 0003: files from before a reinstall are handled, by picking them.

## Alternatives considered
- R2: keep the permission and file a Play declaration. Rejected: a real chance of rejection for a feature used once
  after a reinstall.
- R3: product flavours, one with the permission for GitHub and one without for Play. Rejected: two builds that can
  drift, and users couldn't move between channels freely.

## Consequences
- The release key is also the Play upload key: it must never leak or change (ADR 0005, 0013).
- Receipts that are matched come back as app-owned copies in `Pictures/Expenses/Restored/` (the original keeps its
  name, so a copy beside it would be renamed). Their clean-up clock starts again at the day they are picked.
- Receipts that aren't picked stay "isn't on this phone".
- A privacy policy is published from `docs/privacy.md` (GitHub Pages) for Play's listing.
