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
- ADR 0017's note that matched receipts come back as copies in `Pictures/Expenses/Restored/` no longer applies to new
  runs; the app still reads that folder for copies made by earlier versions.
