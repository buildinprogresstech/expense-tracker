# 0020. The app is called Sumbook

- Status: Superseded by 0022
- Date: 2026-12-28

## Context
The Google Play listing needs a distinctive name. "Expenses" (the launcher label) and "Expense Tracker" (the README and
the privacy page) are generic, and many apps use them.

## Decision
- The app's user-facing name is Sumbook. The launcher label (`android:label`) is "Sumbook" from 0.11. The Play title is
  "Sumbook: Receipt & Expense". The privacy policy and the docs site title say Sumbook.
- These keep their old names on purpose:
  - The applicationId and package `io.github.buildinprogresstech.expenses`: updates and the Google OAuth client depend
    on them (ADR 0005, ADR 0017).
  - The receipt folders `Pictures/Expenses` and `Documents/Expenses`: receipts already saved there are found by that
    path (ADR 0003, ADR 0018).
  - The Drive backup folder "Expenses backups": it is looked up by name (`DriveBackupTarget.kt`), so renaming it would
    orphan existing backups and break Restore.
  - `Theme.Expenses`: internal, not shown to anyone.
  - The Dashboard heading "Expenses": it names a section (the list of expenses), not the app.
  - The README title "Expense Tracker", for now.
  - The release artifact names `expenses-*.apk` and `expenses-*.aab`.

## Alternatives considered
- Renaming the applicationId, folders and Drive folder too. Rejected: it would break updates, sign-in, existing receipt
  files and existing backups for a name nobody sees.

## Consequences
- Installs from before 0.11 show "Expenses" in the launcher until updated; the privacy policy says so.
- Some places still say "Expenses" (folders, the Drive folder, file names). That is expected, not a missed rename.
