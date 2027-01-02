# 0036. Planner: a plan you read, edited per category in a sheet; lines are called items

- Status: Accepted
- Date: 2027-01-02
- Extends: 0024, 0030, 0032
- Supersedes in part: 0030 (its on-screen labels) and 0032 (the Planner's drafts and which dialogs are kept)

## Context
The Planner (`BudgetPlanContent`, ADR 0024) was one long form: every category and every budget line
(ADR 0030) had the same amount field, period toggle and buttons, stacked without a clear boundary between
categories. Splitting a budget into lines produced rows that looked like new categories. Saving was one
page-wide "Save budgets" button at the bottom, so drafts typed at the top were easy to forget or lose off
screen. Yet the reason to open the Planner is mostly to check whether the plan still fits how the household
spends, and only occasionally to change one category.

## Decision
- The Planner's groups list read-only category rows (`PlanCategoryRow`), separated by dividers, not inline
  editing controls. Each row shows the category's emoji and name, its budget amount ("$650.00 a month", or
  "$2,400.00 a year" with "≈ $X a month") or "Set a budget" when it has no budget, and its spending progress:
  - Monthly budget: a bar and text for the last full month (`fullMonthsBefore(today, 1)`), only when there
    is history before that month (`hasHistory`); filled to min(1, spent ÷ budget), Red when over and Green
    otherwise, with "$X over" or "$X left".
  - Yearly budget: the same bar and text over the last 12 full months, the review's window (ADR 0029).
  - Yearly budget with only 1–11 full months of history: no bar, only the spent amount over those months
    and "N of 12 months". With no full month of history yet, no bar.
  - No progress figure (no budget, or no full month of history): "Spent $X in <month>" when anything was
    spent last month, otherwise nothing.
- A category with no budget (or a broken-down total ≤ 0) shows "Set a budget". In each group, categories with
  a budget come first and the rest follow (`budgetedFirst`), each part keeping category-list order.
- When a category is broken down, its items are listed under its row, indented behind a left rule, with
  their amounts and periods and the Adjustment in Amber. They aren't tappable on their own; tapping the row
  opens the sheet.
- Tapping a row opens that category's bottom sheet (`CategorySheet`, `CategorySheetContent`):
  - It edits the amount and period (or the items, when broken down) and the group (a chip whose menu moves
    the category at once). It has its own Save, which sends only that category's typed amounts, periods and
    item changes through the existing `saveBudgetPlans` (one transaction, no repository change).
  - On a successful save the sheet closes and the page shows "✓ Saved". A refused amount keeps the sheet
    open with the reason in its status line and the typed values intact. The page's status is cleared when
    a sheet opens, so a stale message never shows in it.
  - Structural edits apply at once through the existing `LineEdit` paths: breaking down, adding, renaming,
    moving to another category, reordering, removing, Back to one amount, removing the Adjustment, and the
    group move. Breaking down is disabled while the amount or period has unsaved changes. Typed item amounts
    survive structural edits because their drafts are keyed by item id.
  - With unsaved amount or period changes in this category, swipe-down, a scrim tap and Back keep the sheet
    open and ask "Discard changes to <c>?" ("Keep editing" or "Discard", which clears this category's drafts
    and closes). With no changes the sheet closes at once.
  - There is no page-wide "Save budgets" button.
- Income leaves its own card and is edited in a "Monthly income" dialog opened from the Plan summary card
  (the old income summary now lives in that card, which is tappable, with an "Edit income" / "Add income"
  button). Save checks the input with `parseIncome` first: on failure it shows the problem in the dialog and
  stays open; on success it calls `onSaveIncome` and closes.
- Budget lines are called "items" on screen and in user-facing core messages: "Break down <c>", "＋ Add an
  item", "Back to one amount", "Add an item to <c>", "Rename item", and `BudgetLines.kt`'s refusal messages
  (and the matching `saveBudgetPlans` message). Code identifiers (`BudgetLine`, `LineEdit`, `linesOf`,
  `starterLines`, `BUDGET_SO_FAR`), test tags (`line-*`, `add-line-<c>`) and the `budget_lines` table, backup
  format and stored item names are unchanged. "Budget so far" stays the first item's name on break-down.
- Saveable state on the Planner: the open sheet's category, the drafts (`typed`, `periods`, `lineTyped`,
  `linePeriods`, keyed by `state.saves`), and the income dialog's open flag and text are `rememberSaveable`,
  so an open sheet and its drafts and an open income dialog survive rotation and process death. The Add item,
  Rename, Move, Back to one amount and Discard dialogs are still not kept (superseding 0032's "its dialogs
  are not kept" for these two only).
- `planProgress` and `budgetedFirst` live in `core/PlanProgress.kt` (Rule 1), reusing `fullMonthsBefore`,
  `monthlySpend`, `hasHistory` and `r2` from `BudgetReview.kt` and `derivedPlan`'s already-derived totals in
  `plans`. `BudgetPlanScreen` passes the resulting `progress` map and `itemExamples` (up to 2 starter item
  names per category, for the "Break it down" hint) in `BudgetPlanState`. UI colours use only the theme's
  colour scheme and the existing Green / Red / Amber / Muted colours.

## Alternatives considered
- A box around each category in the current form: rejected — it decorates the problem instead of fixing it;
  every field still competes for attention and the page-wide Save stays.
- Year to date for yearly budgets: rejected — the comparison resets every January, so early in the year
  almost nothing is spent against the whole year's budget.
- A prorated partial bar for yearly budgets (comparing spending to budget × months elapsed): rejected — one
  annual payment (such as insurance) looks like an overspend.
- No bar for yearly budgets: rejected — you couldn't check a yearly budget against spending at a glance.
- Keeping a page-wide Save: rejected — that's the form again, and drafts get lost off-screen.
- Calling lines "parts" or "sub-budgets" instead of "items": rejected — longer, and "sub-budgets" suggests
  separate budgets rather than one budget made of parts; "items" is plain and fits both ordinary categories
  and bills.
- Hiding categories without a budget behind "No budget yet" chips: rejected — they hide the category from
  the list. Sorting no-budget rows to the bottom of their group was chosen instead (a row moves up into the
  budgeted part once its first budget is saved, and back down when cleared).

## Consequences
- The Play listing's Planner screenshot changes; after re-recording on CI and merging, it reaches Play at
  the next `v*.*.*` tag (ADR 0026, ADR 0028). Roborazzi references and the `category-sheet*` and
  `income-dialog` screenshots are recorded on CI.
- Maestro flows and tests tap `plan-row-<c>` to open the sheet, then use the existing field tags inside it,
  `sheet-save` to save and `edit-income` for income. `BudgetPlanContentTest` loses its page-wide Save test
  because that behaviour is gone (Rule 3).
- "Items" on the Planner may overlap in the user's mind with receipt line items (which itemize a receipt,
  not a budget). They never appear on the same screen; watch tester feedback.
- Saving happens per category from its sheet and closes the sheet only on success; income's refused
  pre-check keeps its dialog open. Group and structural item edits still write immediately, without a Save.
- ADR 0030 and ADR 0032 keep their historical text and are marked superseded in part; 0031 is unchanged.
