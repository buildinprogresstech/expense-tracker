# 0029. Budget review: over-budget suggestions, rebalancing, nudge and last-month hints

- Status: Accepted
- Date: 2026-12-31
- Extends: 0024

## Context
Budgets drift from real spending. A category that keeps going over budget needs a higher amount, but raising
one quietly breaks the balance with income. ADR 0024 added budget groups, income and monthly or yearly
amounts on the Budget plan page.

## Decision
- The review window is the 3 full calendar months before this month, never the current month. The median of
  those 3 months' spending is the category's "typical" month.
- A monthly budget category is flagged only when spending was strictly more than
  budget × (1 + threshold/100) in each of the 3 months. For a Yearly budget, the 12 full months' total is
  compared with amount × (1 + threshold/100).
- History is required: the earliest expense on the phone must be on or before the first day of the window.
- Suggested new amounts are rounded up: under 1,000 to the next 10, otherwise to the next 50.
- A source that pays for a raise must have a Monthly budget and spending > 0 and < budget in each of the 3
  months, so unlogged bills like Housing or Insurance aren't offered. A source's floor is its median rounded
  up, and its spare is budget − floor. Sources are ordered by larger spare first, up to 3.
- Savings categories (their resolved group is "Savings" ignoring case, or the category is "Savings") are
  never preselected. They are offered separately, at most 2. "Only raise" is always offered.
- Applying a suggestion goes through `saveBudgetPlans`: one transaction, the same validation, and each
  category's period kept.
- The threshold is meta `budget.reviewThreshold`: 5, 10, 15, 20, 25 or 50 percent, or off. The default is 15.
  It is backed up through meta and is not in `AppSettings`.
- Keep hides a category's suggestion for 3 months. Later hides the dashboard card for the calendar month.
  The planner nudge's Not now also lives in SharedPreferences `ui`, under keys `review.keep.<lower-case category>`,
  `review.laterMonth` and `plan.nudgeDismissed`. These are phone-only and never backed up.
- The planner nudge shows after 30 days of history with no budgets and no income.
- The last-month hint ("spent $X in Nov") and the pace line in the Plan summary come from the same rules.
- Spending counts as on the dashboard (`spendAmount`): home amount for foreign rows, 0 while waiting for a
  rate, refunds subtract, and split rows count under their own category.
- Savings is recognised by group name: renaming that group makes its categories ordinary sources. Accepted.
- Rules are in `core/BudgetReview.kt`.

## Alternatives considered
- Line items inside categories, with an Adjustment line to balance: deferred — needs superseding ADR 0024,
  DB v7 and backup v5.
- A separate review screen: rejected — the Budget plan page already has income and amounts.
- A separate "Unplanned" source: merged into "Only raise" — leftover income isn't stored, so it is the same
  change.
- Backing up the Keep dates: rejected — seeing a dismissed suggestion again after a restore is harmless.

## Consequences
- Extends ADR 0024 with no database or backup format change (DB v6, backup v4). Older apps ignore the meta key.
- Foreign expenses count at their home amount, as on the dashboard.
- Dismissed suggestions (Keep, Later, Not now) may come back after restoring on a new phone.
- Line items inside categories are a later step.
