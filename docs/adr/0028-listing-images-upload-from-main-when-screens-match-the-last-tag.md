# 0028. Listing images upload from main when the screens match the last tag

- Status: Accepted
- Date: 2026-12-31
- Supersedes: 0021 in part (where the key lives), 0026 in part (when the images are uploaded), 0027 in part (where PLAY_MANAGED_PUBLISHING is set)

## Context
ADR 0026 uploads listing images only on release tags, so a fixed flow waits for a release to reach Play. Two CI builds
of the same screens differed by one pixel (`screenshot-4.png`, pixel (88,1954)), so comparing byte hashes alone would
send unchanged images for review on every rebuild.

## Decision
- `play-listing.yml`'s `upload` job on `main` uploads after `publish`, only when the screenshot references and launcher
  icon match the latest `v*.*.*` tag. When they differ, or there is no release tag yet, it skips with a summary line.
- It runs in environment `Listing` (deployment branch policy: branch `main` only), which holds the same
  `PLAY_SERVICE_ACCOUNT_JSON` as `Prod` and the variable `PLAY_MANAGED_PUBLISHING=on`.
- It uses ADR 0027's script: when Play already has changes in review, the job fails and the owner re-runs `upload` after
  that review ends, and only on the newest run. The tag's `play-images` job stays as a catch-up for images skipped or
  failed on `main`.
- Before replacing `listing-images`, `publish` keeps the previous branch's bytes for PNGs that differ from it by at
  most 64 pixels (`keep_unchanged.py`); it only treats a missing branch as having no previous images.
- ADR 0027's commit rules stand: commit without `changesNotSentForReview`, with
  `changesInReviewBehavior=ERROR_IF_IN_REVIEW`, only when `PLAY_MANAGED_PUBLISHING` is `on`.

## Alternatives considered
- Let `main` deploy from `Prod`: rejected, because it would expose the `RELEASE_*` signing keys.
- A second, store-listing-only service account for `Listing`: safer, but the owner chose one account to manage.
- Always upload from `main` regardless of the last tag: unreleased screens could go live with an unrelated Publish.
- Warn and pass on failures (or on changed screens): failures go unnoticed.

## Consequences
- Workflows on `main` can read a key that can upload to testing tracks and edit the store listing; it still can't reach
  production, and `main` changes only through reviewed PRs with CI green (ADR 0013 unchanged for `RELEASE_*`).
- Rotating the service account key means replacing it in both `Prod` and `Listing`; turning off Managed publishing means
  unsetting `PLAY_MANAGED_PUBLISHING` in both.
- A fixed flow reaches Play without a release, and Managed publishing holds it until the owner presses Publish.
- The screenshots show last month's data (`make-listing.sh` uses `date.today()`), so a rebuild in a new month really
  changes them and sends them for review.
- The `play-listing` artifact holds the raw build while `listing-images` holds the stabilised bytes Play gets (this
  refines ADR 0025's "artifact and branch are the official set").
- If a tag is pushed while `main`'s images are in review, the tag's `play` commit uses Play's default review behaviour
  and may cancel and resubmit that review; nothing goes live either way.
- Re-run `upload` only on the newest run: re-running an old one cancels a newer run's `upload` through the workflow's
  concurrency group.
