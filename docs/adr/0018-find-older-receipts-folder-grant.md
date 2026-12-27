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
  lists the receipt folder, not its own root. A pick is kept when it is, or is above, any receipt folder still missing
  (`pickedFolderFor`); otherwise it is dropped (the picker only gave a temporary grant, so a grant the user already had is
  never touched), the app says so, and it moves on to the next folder. Grants to unrelated folders (for example from
  v0.8.0) are ignored.
- A file found through a grant counts its age from the later of its own date and the time of the grant
  (`UriPermission.persistedTime`, `folderFileSavedAt`), so older receipts get a full clean-up period after they are found.
  A grant that is removed and made again is a new grant with a new time, so it starts a new period. The file's own
  date is still what the gallery shows and sorts by.
- The clean-up decides per file name, from the newest copy: a name that is on the phone twice (a v0.8.0 copy in
  `Restored/` and the original) is deleted, every copy of it, only when all its copies are due. The gallery shows one tile
  per name; counts and dialogs count files.
- A file in a granted folder is never offered to Android's delete dialog (that works only for the gallery's own files):
  if its folder access was removed, deleting it fails and the file stays.
- A v0.8.0 copy in `Pictures/Expenses/Restored/` and the original it was copied from can both be listed; deleting a receipt,
  a tile or running the clean-up removes every file with that name (receipt names only).
- ADR 0017's note that matched receipts come back as copies in `Pictures/Expenses/Restored/` no longer applies to new
  runs; the app still reads that folder for copies made by earlier versions.
