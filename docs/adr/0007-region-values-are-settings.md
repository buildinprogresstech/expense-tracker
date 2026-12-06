# 0007. Region-specific values are settings, not constants

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commits 63cd765, 848748c, plan "Tax region: Other region")

## Context
The app first assumed Ontario. Other provinces, and other countries, have other tax rates, currencies and categories.

## Decision
Tax region (`TaxRegion`: a Canadian province or territory, or "Other region" with an optional name and its own rates),
currency and categories are settings stored in the database (`AppSettings`, `TaxRegions` in `core/Settings.kt`). New
installs get a first-run setup (`SettingsUi.kt`). The time zone is the phone's. `core/` takes these as parameters and
take the region, currency and categories as parameters. The Canadian rate table (`TaxRegions`) is data the user picks from, with Ontario and CAD as first-run defaults. `TaxRegion.canadian` decides whether the Canadian tax-code legend goes in the Gemini prompt.

## Alternatives considered
Not recorded.

## Consequences
- Rule 8 in AGENTS.md: new region-specific values are settings.
- Changing an expense's currency drops its stored line items (ADR 0009).
