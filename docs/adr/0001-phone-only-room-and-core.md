# 0001. Phone-only: data in Room on the device, rules in `:core`

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commit 509a6e6 "store expenses on the phone in Room")

## Context
The app began as a front end for an n8n backend that held the data in a sheet. The goal is an app that needs no server
and no account with us.

## Decision
Expenses, budgets, categories, settings and receipts' line items live in a Room database on the phone
(`Database.kt`, `ExpenseRepo` in `Expenses.kt`). What gets saved, deleted or split is decided by pure functions in
`:core` (`core/ExpenseRules.kt`, `core/Split.kt`) and written in one transaction.

## Alternatives considered
Not recorded.

## Consequences
- Schema changes follow "Database changes" in AGENTS.md (version bump, migration, committed schema, migration test).
- Logic that decides money, dates, categories or what is saved or deleted needs unit tests in `:core` (Rule 1).
