# 0006. Foreign expenses keep their own amount and currency; totals use a home amount

- Status: Accepted
- Date: 2026-12-05 (recorded after the fact; decided in the plan "Travel: foreign currencies, receipts and splits", commits c4d1082, 67145c7, a58995c)

## Context
Travel puts receipts in other currencies in the same lists and totals as home ones.

## Decision
A foreign expense keeps the amount and currency on the receipt. Totals use a home amount, from one of:
- a rate fetched from frankfurter.dev (blended central-bank reference rates, not ECB only; only currency codes and
  dates are sent),
- a rate the user typed,
- a statement amount the user typed.

The maths is in `core/Fx.kt` (`spendAmount`, `applyRate`, `needsRate`, `convertSplit`). The app fetches with `FxClient`
and `FxWorker` (`app/…/Fx.kt`) and caches rates in the `fx_rates` table (`FxRateRow`). The cache is not backed up. Backup
format 2 carries each expense's home amount, rate and source.

## Alternatives considered
Not recorded.

## Consequences
- An expense with no rate yet counts as waiting (`waitingCount`) until a rate arrives or one is typed.
- A split keeps the real rate on every row.
