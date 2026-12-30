# 0012. Monthly budgets per category

- Status: Superseded by 0024
- Date: 2026-12-05

## Context
Budgets already had a table (`budgets`, `BudgetRow`) and were shown on the dashboard, but they could only come from the old
n8n data or a backup. The user needed to set them on the phone.

## Decision
A budget is one monthly amount per category, in the home currency, the same every month. There is no separate overall
total: the dashboard's total budget is the sum of the category budgets.

They are edited in Settings → Budgets (`BudgetEditor` in `SettingsUi.kt`), with an "Edit budgets" link on the dashboard.
`editBudgets` in `core/Budgets.kt` decides the result: only the typed fields change, amounts are read like any price,
a blank or zero amount removes the budget, and a negative, too large or non-numeric amount, or a category not on the list,
is refused with every reason listed and nothing changed. Saving goes through `saveBudgets` in the repository.

Removing a category deletes its budget (`budgetsAfterCategoryEdit`). Stored expenses are still not touched (ADR 0010).

## Alternatives considered
- A separate overall total, and a different amount per month: left out to keep the editor to one field per category.

## Consequences
- A budget for a category that is not on the list (for example from an old backup) is dropped when read, so it doesn't count.
- Budgets are part of the backup (ADR 0004) and are replaced on restore.
