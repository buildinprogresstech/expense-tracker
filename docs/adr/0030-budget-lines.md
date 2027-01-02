# 0030. Budget lines: splitting a category's budget into lines

- Status: Accepted; superseded in part by 0031, 0036
- Date: 2026-12-31
- Supersedes in part: 0024 (the rejected line-items alternative)

## Context
ADR 0024 gave each category one amount and rejected template-style line items inside a category. ADR 0029's
review later deferred line items with an Adjustment line until an ADR superseded that part of 0024. A
category like Utilities still bundles Hydro, Gas, Water and Phone into one figure, so the user can't see
what the amount is made of or let the review balance a raise without breaking that breakdown.

## Decision
- A category's budget can be built from named lines (Utilities = Hydro + Gas + Water + Phone), opt-in per
  category via "Split into lines". Simple categories stay one amount.
- Each line has a monthly or yearly period. The category's total is the sum of its lines in one period:
  Yearly if any line (including the Adjustment) has a yearly period and an amount other than 0 (monthly lines
  × 12 plus yearly lines), otherwise Monthly. A total ≤ 0 means the category has no budget, but its lines are kept.
- On split, if the category had a budget, a first line "Budget so far" holds that amount and period so the
  total doesn't change. Starter lines (2–4 by category, Canadian regions differing via `TaxRegion.canadian`:
  Utilities starts with Hydro in Canada else Electricity; Savings gets RRSP/TFSA/FHSA/Emergency fund in Canada
  vs Retirement/Investments/Emergency fund) are added at 0. A category with no starters gets only
  "Budget so far", or one 0 line named after the category if it had no budget.
- Moving a line into a plain category splits that category first: its plain budget becomes its "Budget so
  far" and no starters are added on a move. A source left with no lines has no budget.
- "Use one amount" keeps the derived total as the category's single budget and deletes the lines.
- The only Adjustment line comes from the budget review's Set (`applyBudgetChanges`): a lined category gets
  its Adjustment set so the total equals the target (it can be negative; 0 removes it). There is at most one
  per category; it can't be renamed or moved, only removed with ✕.
- Removing a category in Settings deletes its `budgets` row (as today) and moves its lines to unassigned
  (`category` = `''`, `removedFrom` = the category's name), dropping its Adjustment line. They show in a
  "Needs a category" card where they can be moved to another category or deleted; re-adding a category with
  the same name doesn't pull them back.
- Limits: at most 20 lines per category; names 1–40 characters, unique per category ignoring case;
  "Adjustment" is reserved.
- Line amounts are saved with "Save budgets", all or nothing.
- Review rules don't change: a category with a non-zero yearly line is Yearly, so the review treats it as yearly.
- Storage:
  - `budget_lines` table (database v7): id, category (`''` = unassigned), name, amount, period,
    kind (`line` or `adjustment`), position, removedFrom.
  - Lines are an editing layer over `budgets`: every line change rewrites the affected categories' `budgets`
    rows in the same transaction, so everything that reads budgets (dashboard, totals, summary, review) is
    unchanged.
  - Backup format v5 adds `budgetLines` (budget rows stay too); restoring a v5 backup recomputes lined
    budgets from the lines.
  - Rules are in `core/BudgetLines.kt`.

## Alternatives considered
- Computing budgets from lines on read: rejected — it touches every consumer of budgets (dashboard, totals,
  summary, review).
- An editable total with an Adjustment for overrides: rejected — two places to edit the same amount.
- Lines for every category: rejected — opt-in keeps simple budgets simple.

## Consequences
- A v4-only app refuses a v5 backup ("made by a newer version"); backups v1–v4 restore without lines.
- Currency changes don't convert lines (as with plain budgets).
- Gemini prompts, categories and expenses are untouched.
