# 0019. The theme is a phone setting applied with UiModeManager

- Status: Accepted
- Date: 2026-12-27

## Context
The app only had a light look. Dark mode needs a user choice (System, Light, Dark) that the whole app follows at once:
Compose colours, the window behind them (no white flash on start) and the system bar icons. A choice made only inside
Compose leaves the window and the bars following the phone, so forcing Dark on a light phone flashes white and gives
dark bar icons on a dark bar.

## Decision
- The theme is System, Light or Dark, default System (`ThemeMode`, `themeModeFrom` in `core/Appearance.kt`).
- It is kept in the SharedPreferences file `ui`, key `theme`, on this phone only: not in the `meta` table, not in a
  Drive backup (so no backup format change, and a restore doesn't touch it), and not in Android's backup
  (`allowBackup` is false). After a reinstall it is System again.
- It is applied with `UiModeManager.setApplicationNightMode` (SYSTEM → AUTO, LIGHT → NO, DARK → YES) from
  `ExpenseApp.onCreate` and `setThemeMode`. `ExpenseTheme` reads `isSystemInDarkTheme()`.
- `MainActivity` handles `uiMode` itself (`configChanges`) and calls `enableEdgeToEdge()` again, so a theme change
  recomposes in place and doesn't recreate the activity or drop what is open.
- Semantic colours (`Muted`, `Green`, `Amber`, `Red`, `Indigo`) pick their light or dark value; screens use theme roles,
  not fixed colours. The camera screen, the receipt viewer and the category colours are the same in both themes.

## Alternatives considered
- A Compose-only override (`ExpenseTheme(dark = preference)`). Simpler, but the window background and system bars keep
  following the phone, so it flashes and mismatches. Rejected.
- Storing the theme in `meta` and backups. Rejected: it is about this phone's screen, not the user's data.

## Consequences
- Needs minSdk 31 (already the case).
- The theme survives app restarts through the prefs; the system also remembers the per-app night mode, and
  `ExpenseApp.onCreate` re-applies the saved one so the two can't drift.
