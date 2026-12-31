# 0026. A release tag also uploads changed listing images to Play, held until the owner sends them for review

- Status: Superseded in part by 0027 (how the images are committed) and 0028 (when they're uploaded)
- Date: 2026-12-30
- Supersedes: 0021 in part (the service account's permission)

## Context
ADR 0021 let the service account only release to testing tracks, so listing images were uploaded by hand after
every screen change. ADR 0025 now builds them on CI.

## Decision
- In Play Console the service account has "Release apps to testing tracks" and "Manage store presence" for Sumslip
  only. Still no production, admin or financial data.
- A `v*.*.*` tag runs `play-images` after `play`, in `Prod`.
- It uploads images from `listing-images` only if the screenshot references and launcher icon at the tag equal
  those at `SOURCE`.
- `.github/scripts/play-listing-images.py` replaces only image types whose SHA-256 differ (feature graphic, icon,
  phone screenshots, en-US), and commits with `changesNotSentForReview=true`, so they wait in Publishing overview
  until the owner sends them for review with the release.
- If the first run shows they went into review on their own, Managed publishing is turned on, so nothing goes live
  before the owner presses Publish.
- The script only touches images, never listing text.

## Alternatives considered
- Keep uploading by hand: error-prone, and stale images were the problem.
- fastlane supply: rejected in 0021 (Ruby for one upload).
- Add images in the `play` job: re-running it would try the AAB again, which Play refuses.

## Consequences
- The service account could change listing text if its key leaked. Rotate it as ADR 0021 says.
- A wrong image is fixed by fixing the flow, merging, and re-running `play-images`.
- To stop image uploads, remove "Manage store presence"; `play-images` then fails after the release and draft are out.
- New listing languages need their own images, handled when added.
