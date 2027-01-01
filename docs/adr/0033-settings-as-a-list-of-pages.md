# 0033. Settings as a list of pages

- Status: Accepted
- Date: 2027-01-01

## Context
Settings had 10 sections on one scrolling page. Finding a setting meant scrolling past all the others,
and Maestro flows had to scroll and guess where a section stopped on a screen whose length kept growing.

## Decision
- Settings opens a grouped list of rows with a one-line summary under each title (`SettingsSummary`,
  `settingsSummary`, `SettingsListContent` in `SettingsUi.kt`).
- The groups and rows are:
  - Reading receipts: Gemini, Receipt photos.
  - Money: Categories, Tax region, Currency & rates.
  - Your data: Backups.
  - App: Appearance, About.
- Tapping a row pushes one page for that row (`SettingsPage`, `Screen.SettingsDetail` in `AppRoot`).
  Each page is framed by a ← back arrow and its title, and shows the same editors the one-page Settings had
  (`SettingsPageScreen`). Back returns to the list, then to where Settings was opened from.
- Currency and Exchange rates share one page, "Currency & rates", because currency and its rates are
  edited together.
- Budgets are not in Settings; they live on the Planner (ADR 0032).
- The "Set rates" waiting-for-a-rate note on Home opens Currency & rates directly, not the Settings list.
- The time-zone line stays as a footnote under the list.

## Alternatives considered
- Collapsible sections on one page: rejected — still one long scroll of headers and summaries, with expand state to keep and more scrolling to reach the lower sections.
- A search field at the top of Settings: rejected — a second navigation path and search matching to maintain for a small, fixed set of settings.

## Consequences
- Each page reuses today's editors unchanged; only the frame around them is new.
- Maestro flows reach a section by opening Settings and tapping the row's `settings-*` test tag.
- A new setting needs a page of its own, or a row on an existing page with its summary added to `settingsSummary`.
- The list and its dark variant are in `Gallery` (`settings-list`, `settings-list-dark`), so their reference screenshots are recorded on CI.
