# 0025. Play listing images are built by CI from made-up data, published to the listing-images branch and shown in the README

- Status: Accepted
- Date: 2026-12-30

## Context
The Play listing images were made by hand with scripts outside the repo and went stale when the budget screens
changed. The repo README had no pictures.

## Decision
- Scripts in `distribution/listing/` make the images from made-up data only, with no Gemini key, on an emulator only.
- `play-listing.yml` builds the five 1080×2100 screenshots, the 512 px icon and the 1024×500 feature graphic after
  merges to `main` that change `app/src/test/screenshots/**`, `app/src/main/res/mipmap-*/**`,
  `distribution/listing/**` or the workflow; on PRs that change the tool (no publishing); and by hand.
- They become the 90-day artifact `play-listing`.
- On `main` only, a separate job with `contents: write` and no third-party code besides download-artifact
  force-pushes them to the unprotected branch `listing-images` as one commit with a `SOURCE` file (the `main`
  commit they came from).
- The README shows screenshots 1, 4 and 5 from that branch. Nothing is committed to `main`.
- Uploading them to Play is ADR 0026.

## Alternatives considered
- Committing to `main`: refused by ADR 0013's ruleset, and it grows history.
- A bot PR: `GITHUB_TOKEN` PRs don't start CI, so it would need a PAT or App secret.
- Release assets: a fake release among the APK releases.
- Running on every PR: slow, and the images go nowhere.

## Consequences
- A screen changed on purpose updates the README pictures after merge.
- The flows must follow label changes; the tool's PR run shows when they don't.
- `listing-images` must not be protected or edited by hand.
