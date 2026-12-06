# 0009. Split receipts are extra rows with id `<fileId>~<category slug>`

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; ported from the n8n backend, then extended by the Travel plan)

## Context
One receipt can be split across categories item by item (or by share, for a foreign receipt).

## Decision
A split receipt becomes several rows whose ids are the receipt's id, `~` and the category slug
(`Expense.SPLIT_SEPARATOR` in `core/Expense.kt`; `core/Split.kt`). Category names can't contain `~` (ADR 0010). A part
can't be deleted alone (`planDelete` in `ExpenseRules.kt`: "Move its items back with Items & split instead");
deleting the receipt deletes its parts. Line items are stored per receipt. Changing an expense's currency drops its
stored items and read results, so they are read again for the new currency (`ExpenseRepo.save`). A split receipt's
currency can't be edited and its rows must share one currency.

## Alternatives considered
Not recorded.

## Consequences
- Code that needs the receipt behind a row uses `baseFileId`.
- Receipt file names use the part before `~`.
