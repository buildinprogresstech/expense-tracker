# 0003. Receipt files live in the gallery and are never backed up

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commit a5b4274)

## Context
Receipt photos and PDFs are large and the user wants to see them in their own gallery. The Drive backup is a small
file of data.

## Decision
Receipt files are saved in the phone's gallery (`Pictures/Expenses`; PDFs in `Documents/Expenses`) as
`receipt-<fileId>.jpg|pdf`. `ReceiptStore` and `GalleryStore` (`Photos.kt`) are the access; `FolderReceiptStore`
stands in for tests. Files older than the `photoDays` setting (default 30) are cleaned up, except kept ones;
`photosToClean` in `core/ReceiptFiles.kt` decides which; `PhotoCleaner` and `PhotoCleanupWorker` (`Photos.kt`) run it. Receipt files are never part of a backup.

## Alternatives considered
Not recorded.

## Consequences
- After a reinstall Android no longer counts old files as the app's. They are visible only with photo access or a
  picked folder, and deleting them needs Android's confirmation. Code must handle both cases.
- A restore on a new phone brings back the data, not the pictures.
