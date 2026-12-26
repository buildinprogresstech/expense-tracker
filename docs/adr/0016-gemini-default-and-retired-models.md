# 0016. Gemini default is 3.5 Flash-Lite; retired models are replaced on read

- Status: Accepted
- Date: 2026-12-26

## Context
ADR 0014 made the model a setting with default `gemini-3.5-flash`, which Google is retiring (it is gone from the pricing
page). Flash models doubled in price on 1 Jan 2027. An eval on 2026-12-26 (8 field receipts, 4 item lists) scored
`gemini-3.5-flash`, `gemini-3.5-flash-lite` and `gemini-3.6-flash` the same (all correct). Flash-Lite costs $0.30 / $2.50
per 1M input / output tokens against $1.50 / $7.50 for 3.6 Flash from 2027.

## Decision
- `GeminiModels.DEFAULT` is `gemini-3.5-flash-lite`. The user can still pick another model in Settings.
- `GeminiModels.REPLACED` maps retired model names to their replacement. `settingsFromMeta` applies it, so a saved or restored
  `gemini-3.5-flash` becomes the default. Later retirements add a line to that map.

## Consequences
- Existing installs move to the new default when they update; a backup made earlier restores to it too.
- The eval set is small and made up; if real receipts read worse, the user picks a bigger Flash model.
- Adds to ADR 0014; nothing in it is superseded.
