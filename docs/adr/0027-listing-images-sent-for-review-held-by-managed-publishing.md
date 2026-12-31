# 0027. Listing images are sent for review on upload and held by Managed publishing

- Status: Superseded in part by 0028 (where PLAY_MANAGED_PUBLISHING is set)
- Date: 2026-12-31
- Supersedes: 0026 in part (how the images are committed)

## Context
ADR 0026 committed the uploaded listing images with `changesNotSentForReview=true`, so they would wait until the
owner sent them for review with the release. On the first real run (v0.13.0) Play refused the commit twice: "Changes
are sent for review automatically. The query parameter changesNotSentForReview must not be set." Play accepts that
parameter only when an app can't be sent for review automatically (after a rejection). An app in good standing must
commit without it, so the commit always sends the changes for review. Turning on Managed publishing didn't change
that. The `play` job is unaffected: a draft release isn't sent for review.

## Decision
- `play-listing-images.py` commits without `changesNotSentForReview`, so changed images go into review on upload.
- Managed publishing stays on in Play Console: approved images wait in Publishing overview until the owner presses
  Publish, together with the release.
- Play's API can't report whether Managed publishing is on, so the owner states it: the script refuses to commit
  unless the `Prod` environment variable `PLAY_MANAGED_PUBLISHING` is `on`.
- The commit uses `changesInReviewBehavior=ERROR_IF_IN_REVIEW`: if other changes are in review (for example a
  release the owner sent), the job fails, deletes its edit and asks for a re-run after that review, instead of
  Play's default of cancelling that review and resubmitting everything.
- The rest of ADR 0026 stands: the permission, the freshness check, which images are replaced, never listing text.

## Alternatives considered
- Keep `changesNotSentForReview` and retry without it on this error: the retry would always run, and it would hide
  the case where Managed publishing is off.
- Upload images by hand: rejected in 0026.
- No guard variable: if Managed publishing were turned off later, images would go live on approval with no warning.

## Consequences
- Images are reviewed separately from, and possibly before, the release; nothing goes live before the owner publishes.
- Run `play-images` before sending the release for review, or wait for that review to end, else the job fails.
- Turning Managed publishing off means unsetting `PLAY_MANAGED_PUBLISHING` too; `play-images` then fails until it is
  set again.
- v0.13.0's `play-images` can't be re-run with this fix (a re-run uses the tag's script); v0.13.1 carries it.
