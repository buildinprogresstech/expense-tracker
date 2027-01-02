# 0034. Backups can also be saved to and restored from a file

- Status: Accepted
- Date: 2027-01-01
- Extends: 0004

## Context
Backups went only to Google Drive, so a user without a Google account had no way to back up or move their
data to a new phone. The Play listing script also spent about 13 minutes typing expenses and budgets by
hand on an emulator to seed the screenshots.

## Decision
- Backups can also be saved to and restored from a file the user picks with Android's storage picker.
  The Backups page (Settings → Your data → Backups) has two sections: "Google Drive" (unchanged) and
  "Backup file", with "Save to a file…" and "Restore from a file…". When Drive isn't connected, the
  Backups row's summary in Settings is "Google Drive or a file".
- The first-run welcome step offers "Restore from a file…" (no Save). It restores with `keepSetup` so
  the user is still asked for their Gemini key (ADR 0002).
- Format: byte for byte what Drive gets — `encodeBackup(repo.snapshot(now))` from `core/Backup.kt`,
  `BACKUP_VERSION` 5, with no Gemini key, no receipt files and no rate cache. Neither the database
  version nor the backup format version changes.
- Save uses the CreateDocument picker with MIME type `"application/gzip"` and suggests the name
  `sumslip-backup-YYYY-MM-DD.json.gz` (the phone's local date; `backupSaveName`). Drive's `backupTime`
  doesn't match that name, so the keep-7 clean-up never touches saved files. A phone that isn't set up
  saves nothing. After saving, the app shows: "This file isn't encrypted: keep it somewhere private."
  If a write fails, it deletes the partly written document (best effort). Files aren't encrypted.
- Restore uses the OpenDocument picker with `"*/*"` (providers report gzip under various MIME types)
  and checks the content after picking. A file is refused, with nothing changed, when it:
  - isn't a `content://` URI from another app (`isShareableSource`, ADR 0008; owner lookup fails closed);
  - is over 10 MiB (`MAX_BACKUP_FILE_BYTES`), checked by `SIZE` when known and always by a bounded read
    (`readAtMost`);
  - unzips to over 50 MiB (`MAX_BACKUP_JSON_BYTES`, which also guards Drive restores against gzip bombs);
  - isn't gzip, isn't this backup format, has a newer version, or fails `checkBackup`.
- A good file opens a confirmation dialog, "Restore this file?", naming the file. Replace restores in
  one transaction (`ExpenseRepo.restore`), then runs the same after-restore steps as Drive. The picked
  backup is held only in memory, so a rotation drops it.
- `BackupRunner.fileBackup()` and `restoreFrom()` run under the same `runLock` as the daily job,
  "Back up now" and Drive restore. The Backups page has one busy state shared by Drive and file work.
- Saving to a file never writes Drive's `backup.*` meta, so "Last backup" doesn't change.
- Listing: `distribution/listing/make_seed.py` turns `expenses.txt` and the budgets into a v5 seed backup
  dated last month. `make-listing.sh` pushes it to `Download/` and `flows/restore.yaml` restores it on
  first run instead of typing 12 expenses and the budgets. The listing pictures are still taken on the
  R8 release APK.
- Maestro: the fixture `core/src/test/resources/backup-v5-seed.json.gz` (from `make_seed.py --today
  2027-01-15`) is pushed by `.github/scripts/maestro-repeat.sh`, and `.maestro/restore-from-file.yaml`
  restores it, so `release-smoke` tests the feature on the R8 APK.

## Alternatives considered
- A debug-only seeding hook in the app: rejected — the release APK can't have it (and listing pictures
  come from the R8 release APK), and a separate seeding path drifts from real restores.
- Pushing the raw Room database file: rejected — needs a debuggable build and breaks with each schema
  version change.
- Faster typing in the listing flows: rejected — saves about 5 minutes only, still leaves no file backup
  for users and keeps brittle UI typing.
- A mandatory password / encryption for saved files: rejected — a lost password means a lost backup.
  Encryption is left optional as a possible follow-up.

## Consequences
- Extends ADR 0004: backups now have a destination besides Drive, in the same format and with the same
  restore rules.
- The next Drive backup after a file restore holds the restored data and becomes one of the 7 kept.
- Saved files aren't encrypted and hold spending details (never the Gemini key); the warning after
  saving tells the user to keep the file private. An optional password is a possible follow-up that
  leaves the plain format as it is.
- A file restore on a phone with Drive connected replaces the data that Drive's next daily backup
  uploads; restoring an old file can overwrite newer phone data after the confirmation, as on Drive.
- The listing flows no longer type data. Locally `make-listing.sh` now runs in about 3.5 minutes on an
  emulator (previously about 20 minutes on CI; CI time is to be measured after merge).
