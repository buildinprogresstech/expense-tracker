# 0032. Bottom bar: Home and Planner tabs with a raised Add

- Status: Accepted; superseded in part by 0036
- Date: 2027-01-01
- Supersedes in part: 0024 (where the Budget plan opens from)

## Context
Reaching the Budget plan took 2–3 taps: Home → scroll → Edit budget plan, or Settings → Budgets → Open
budget plan. At the same time, Scan and Add floated over the bottom of Home, covering content unless
170dp was kept clear below it.

## Decision
- Home and Planner (the Budget plan page, `BudgetPlanScreen`) are tabs in a bottom bar.
- A raised ＋ Add in the middle opens the Add sheet "Add an expense" with three choices:
  - Scan a receipt: opens the camera.
  - Choose a photo or PDF: uses the system file picker for `image/*` and `application/pdf`, needs no
    permission, and goes through `importUri` (ADR 0008, ADR 0017).
  - Type it in: opens manual entry.
- Home loses its floating buttons. Its top bar is unchanged. The camera keeps its Photo and PDF buttons.
- The bar shows only on the two tabs. Every other screen opens on top of the tabs and hides the bar.
- Back closes the sheet, dialogs or pushed screens first. On Planner, Back goes to Home. On Home, Back
  leaves the app.
- Each tab keeps its saveable state in a `SaveableStateHolder` owned by `AppRoot`, so it survives
  switching tabs, sitting under a pushed screen, rotation and process death.
- The Planner's drafts (typed amounts, periods, line amounts and income) are `rememberSaveable`. Its
  dialogs are not kept.
- The Planner has no ← back arrow in its top bar.
- The review threshold moves to a "Budget review" card at the bottom of the Planner. It leaves Settings,
  and Settings loses its Budgets section.
- Links on Home (the planner nudge, the review card, Set up / Edit budget plan) switch to the Planner tab.
- Navigation stays the app's own stack in `AppRoot` (`Screen.Tabs` root, `MainTab`). The bar and tab
  screens are in `MainTabs.kt`.

## Alternatives considered
- A raised Scan that opens the camera in one tap, with ＋ in Home's top bar: rejected — two places to add;
  the user preferred one entry point, at one extra tap to scan.
- Four slots in the bar: rejected — a raised button can't be centred in four slots.
- A flat bar with no raised button: rejected — ＋ is the primary action.
- Five slots with Receipts and Settings: rejected — crowds the bar; Receipts and Settings stay in Home's top bar.
- Navigation Compose: rejected — a new dependency and rewriting every screen's back handling, for 8
  screens with one root.
- Keeping both tabs composed and hidden: rejected — hidden nodes stay in the semantics tree that Maestro
  and TalkBack read, and keeping composition alive wouldn't help after process death anyway.

## Consequences
- Scanning takes two taps (＋ Add → Scan a receipt) instead of one.
- Listing screenshots 1, 3, 4 and 5 change. They reach Google Play at the next `v*.*.*` tag (ADR 0028).
- Flows tap the tags `tab-home`, `tab-planner`, `tab-add`, `add-scan`, `add-pick` and `add-type`.
- New tab screens must use `rememberSaveable` for anything typed.
- Known limits: if income changes while the Planner is away (for example, after a restore), a typed income
  draft comes back as an unsaved change; after process death a typed income can be lost if the Planner
  shows before the saved data has loaded (the field resets to the saved income); a save in flight when the
  tab is switched is cancelled with the screen, as it was with Back before.
