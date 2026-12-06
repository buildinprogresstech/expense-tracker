# 0004. Backups: own gzipped JSON format on the user's Drive, 7 kept

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commits d8ca9ea, ada042c, e0a0903)

## Context
Data lives only on the phone (ADR 0001), so a lost phone must not mean lost data. There is no server of ours to hold
copies.

## Decision
A daily job writes a backup file to the user's own Google Drive. `core/Backup.kt` is the format (gzipped JSON with its
own format name and version), its checks and the keep-7 rule (`backupsToDelete`). `Backups.kt` has
`BackupRunner` (snapshot, upload, trim, restore), the `BackupTarget` interface and the daily `BackupWorker`.
`DriveBackupTarget.kt` talks to Drive's REST API with the `drive.file` scope, so the app sees only files it made.
A backup holds no Gemini key, no receipt files (ADR 0003) and no exchange-rate cache. A restore replaces everything in
one transaction. A phone that isn't set up is never backed up, so it can't replace good backups.

## Alternatives considered
Not recorded.

## Consequences
- Settings → Backups (`BackupEditor` in `SettingsUi.kt`, also on the first-run welcome step) connects, backs up now, restores and disconnects.
- A file from a newer app version is refused with a message to update; older versions are still read.
- A restore needs the Gemini key typed again (ADR 0002) and loses receipt pictures (ADR 0003).
- Added 2026-12-06: Disconnect also takes the Drive permission back from Google (`GoogleDriveTokens.revoke`); if that fails (offline) the screen says to remove the app in the Google account. A new sign-in waits for a running revoke. Backups already in Drive stay.
- Added 2026-12-06: restoring right after "Restore…" reuses the backup `newest()` already downloaded (cleared on the next look and on disconnect); `DriveBackupTarget` keeps one token for 5 minutes across the calls of a backup.
