# 0011. The old n8n history was imported once; receipt files from that time were not kept

- Status: Accepted
- Date: 2026-12-05 (recorded after the fact; roadmap step 9 removes the bridge)

## Context
Before this app held its own data, an n8n backend did. The history had to come across when the phone became the home of
the data (ADR 0001).

## Decision
`importLegacy` (`ExpenseRepo`) copied the expenses, budgets and categories in one transaction, once (the
`legacy_imported_at` meta row). Rows without a unique fileId got `legacy-<position>` (`core/LegacyImport.kt`). It was
done on the user's phone on 2026-12-05: 117 expenses, checked against the sheet. Old receipt files were deliberately
not downloaded: the user only needs receipts read by this app. No expense data is written to n8n.

## Alternatives considered
Downloading the old receipt files was considered and declined, as above. Others: not recorded.

## Consequences
- Until step 9, receipts logged before this app are fetched from n8n when viewed or split (`Api.kt`, `Config.serverUrl`, `ExpenseApp.receiptFile`) and cached in `cacheDir/receipts`.
- Once the n8n bridge is removed (roadmap step 9), imported rows with a receipt show that it isn't on this phone. The
  `legacy-` ids and the meta row stay. Step 9 adds "bridge removed in <commit>" here.
- Bridge removed in c312d8f (roadmap step 9): `Api.kt`, `core/LegacyImport.kt`, `importLegacy`, the "Old n8n backend" Settings
  section and the n8n address and key are gone. On every start the app deletes `files/config.json` and
  `cacheDir/receipts` if they are there, and `files/expenses.json` only when the `legacy_imported_at` meta row is set
  (`core/OldBackend.kt`); on a phone where the import never finished that file is the only copy and stays.
