# 0018. Find older receipts asks for folder access instead of using the photo picker

- Status: Accepted
- Date: 2026-12-27
- Supersedes in part: ADR 0017 (the photo-picker and `matchPickedReceipts` part only)

## Context
ADR 0017 removed `READ_MEDIA_IMAGES` and made "Find older receipts" use the system photo picker, matching picked files
by their `receipt-<fileId>.jpg` name. An emulator check on Android 16 (API 36) showed the picker returns id names such
as `52.jpg` from `OpenableColumns.DISPLAY_NAME`, so no picked photo matched and nothing was restored, without telling
the user. The app already lists PDFs from a folder the user grants (ADR 0003), and that way keeps real file names.

## Decision
- "Find older receipts" asks for access to two folders with `OpenDocumentTree`, opened at them: Pictures/Expenses, then
  Documents/Expenses. Either can be cancelled; a folder that is already granted isn't asked again.
- The app lists the files of every granted folder by name (`GalleryStore.folderFiles`); `receipt-<fileId>` names link
  to expenses as before. Nothing is copied.
- Still no `READ_MEDIA_IMAGES` or `READ_EXTERNAL_STORAGE` (ADR 0017).
- The photo-picker path (`restorePicked`, `PickedFile`, `matchPickedReceipts`, `ReceiptStore.restore`) is removed.

## Alternatives considered
- Keep the photo picker and match by content or date. Rejected: no reliable link from an image to an expense.
- Bring back `READ_MEDIA_IMAGES`. Rejected: ADR 0017's Play policy reason still stands.

## Consequences
- The user taps "Use this folder" once per folder; in return every older receipt comes back at once, with no copies.
- Files in a granted folder can be deleted by the clean-up without Android's confirmation dialog.
- Only the two receipt folders are ever read or deleted (`coveredFolders` in `core/ReceiptFiles.kt`). A grant counts
  when it is the folder or a parent of it on Android's storage provider, names compared ignoring case; a parent grant
  lists the receipt folder, not its own root. The picker's answer is checked against the folder asked for: any other
  folder is refused and not kept, and grants to unrelated folders (for example from v0.8.0) are ignored.
- A file found through a grant counts its age from the later of its own date and the time of the grant
  (`UriPermission.persistedTime`, `folderFileSavedAt`), so older receipts get a full clean-up period after they are found.
  Granting a folder again starts that period again.
- A v0.8.0 copy in `Pictures/Expenses/Restored/` and the original it was copied from can both be listed; deleting a receipt,
  a tile or running the clean-up removes every file with that name.
- ADR 0017's note that matched receipts come back as copies in `Pictures/Expenses/Restored/` no longer applies to new
  runs; the app still reads that folder for copies made by earlier versions.
