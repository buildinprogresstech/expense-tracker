# 0024. Budget plan: groups, income, yearly amounts and household categories

- Status: Accepted; superseded in part by 0030, 0032
- Date: 2026-12-30
- Supersedes: 0012

## Context
The user's household budget template (Amplifi) had budget groups (Necessary / Discretionary / Investment),
yearly costs counted ÷ 12, and income at the top with "amount remaining to invest or save" (ideally at least 5 %).
ADR 0012 allowed only one monthly amount per category, edited in Settings, and had no groups or income.

## Decision
- A budget is one amount per category in the home currency, typed as monthly or yearly. Yearly counts as ÷ 12 in
  every total. The dashboard's total budget is the sum of the monthly equivalents.
- Categories sit in ordered budget groups (default Needs, Wants, Savings) that the user can add (max 8), rename,
  reorder and remove. A removed group's categories move to a group the user picks. Every category is in exactly
  one group, with defaults from `DEFAULT_GROUP_OF`, else Wants, else the first group.
- One optional monthly take-home income (meta `budget.income`, backed up). The dashboard shows income − spent,
  and the plan shows income − planned with a 5 % saving target.
- Edited on the Budget plan page (`BudgetPlanContent`), opened from the dashboard and Settings → Budgets. Rules
  are in `core/Budgets.kt`, `core/BudgetPlan.kt` and `core/HouseholdCategories.kt`.
- Backup format v4 carries groups, category groups and periods.
- A household checklist adds Housing, Insurance, Kids, Pets, Debt and Savings as normal categories.
- Removing a category still deletes its budget, and stored expenses are never changed (ADR 0010).

## Alternatives considered
- Template-style line items inside a category: rejected — new model and backup shape, double the work. Groups
  above categories keep Gemini's category list short.
- A separate Budget tab: rejected — duplicates the dashboard's budget view.
- Several income lines: left out — one take-home amount is enough to start.

## Consequences
- Supersedes ADR 0012: budgets are no longer only monthly and no longer live only in Settings.
- Backup format becomes v4; an app that only knows v3 refuses a v4 file instead of reading a yearly amount as
  monthly. Backups v1–v3 restore with default groups and every budget monthly.
- Income lives in meta rather than `AppSettings`, so saving settings from scratch never wipes it, and it is
  backed up through meta. It is phone data stored in backups, not a Gemini prompt change.
