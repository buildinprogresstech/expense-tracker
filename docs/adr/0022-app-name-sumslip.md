# 0022. The app is called Sumslip

- Status: Accepted
- Date: 2026-12-28

## Context
ADR 0020 named the app Sumbook. Before the open release we wanted a name that sounds better and says what the app
does. Generic names (Spend Tracker, Receipt Collector, Spendless and many "snap", "slip" and "spend" blends) are taken
by other apps.

## Decision
- The user-facing name is Sumslip: the sum of a receipt slip, the calculator and receipt in the icon. The launcher label is
  "Sumslip" from 0.12. The Play title is "Sumslip: Receipt & Expense". The privacy policy, the docs site, the tester
  guide and the issue forms say Sumslip.
- Everything ADR 0020 kept keeps its old name, for the same reasons: the applicationId and package, the receipt
  folders `Pictures/Expenses` and `Documents/Expenses`, the Drive folder "Expenses backups", `Theme.Expenses`, the
  Dashboard heading "Expenses", the README title and the release artifact names `expenses-*`.
- Supersedes ADR 0020.

## Alternatives considered
- Keeping Sumbook. Rejected: we don't like how it sounds.
- Summarius (Latin for an accountant). Runner-up: no expense app uses it, but it is hard to spell after hearing it, and
  store search reads it as "summary". It is the fallback if a "Sumslip" trademark in software appears.
- Descriptive names (SpendTracker, SpendSnap, Snaptally, Expensely, Receipt Collector, Spendless, Slipbook, KeepSlip and
  others). Rejected: already used by receipt or expense apps.

## Consequences
- 0.11 installs show "Sumbook" and older ones "Expenses" in the launcher until they update. The privacy policy and the
  tester guide say so.
- sumslip.com is an unrelated money-calculator website and sumslip.app is registered, so the app has no domain of its
  own. The docs stay on GitHub Pages.
- No trademark was found for "Sumslip" (searched 2026-12-28). If one appears in software, rename through a new ADR.
- Testers join the Google Group sumslip-testers (Groups can't rename an address). The old sumbook-testers group stays on the Play closed test, so testers who joined before 0.12 keep access.
