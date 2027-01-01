# 0031. A lined budget's period comes from its ordinary lines

- Status: Accepted
- Date: 2026-12-31
- Supersedes in part: 0030 (the Adjustment deciding the category's period)

## Context
ADR 0030 let any line, including the review's Adjustment, make a lined category Yearly. After the review's
Set added a yearly Adjustment to balance a category, switching every ordinary line to monthly left the
category Yearly: its label ("$4,100.00 a year" instead of a monthly figure) was wrong and the review
treated it with 12 months. A leftover adjustment shouldn't decide when the bills are paid.

## Decision
- The period comes from ordinary lines only: Yearly if any ordinary line is yearly with a non-zero amount,
  otherwise Monthly (`periodOf(ordinary(lines))` in `derivedPlan`).
- The Adjustment counts × 12 or ÷ 12 in that period (monthly × 12 in a yearly total, yearly ÷ 12 in a
  monthly total), summed exactly with the other lines and rounded once to the cent. Example: Big trip
  $270 a month + Weekend trips $80 a month + a yearly Adjustment of −$100 gives $341.67 a month (it was
  $4,100.00 a year).
- The review's Set stores a new Adjustment in the ordinary lines' period (`adjustTo` uses `periodOf(others)`),
  so the target is set in that period and future totals add up in it.
- Stored lines aren't rewritten: an existing Adjustment keeps its stored period and amount.
- A yearly Adjustment row shows its yearly amount with "a year" and its monthly equivalent ("−$100.00 a
  year", "≈ −$8.33 a month"). A monthly Adjustment row is unchanged.
- The review follows the category's period as before (it reads the `budgets` row, which the derived plan
  keeps in the ordinary lines' period).

## Alternatives considered
- Rewriting a yearly Adjustment to monthly when the ordinary lines go monthly: rejected because cents drift
  (−$100 becomes −$8.33/mo, which is −$99.96/yr).
- Leaving the Adjustment able to set the category's period as in ADR 0030: rejected — a review leftover
  kept categories Yearly after all their ordinary lines were monthly.

## Consequences
- Budget lines weren't in any release (v0.13.1 came before them), so no stored budget in the wild needs
  recomputing and there is no migration.
- No backup format change: `budgetLines` still stores each line's own period and amount.
- `derivedPlan` and `adjustTo` rules are in `core/BudgetLines.kt`; ADR 0030 otherwise stands.
