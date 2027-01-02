# CI/CD pipeline

How the GitHub Actions workflows test, release and ship Sumslip. This page is a map: the reasons behind each rule
are in the ADRs it links to. It isn't published on GitHub Pages (`_config.yml` excludes it), because the Pages
theme doesn't draw the diagrams; GitHub's file view does.

When you change anything in `.github/workflows/` (or the actions and scripts they run), update this page in the
same pull request ([AGENTS.md](../AGENTS.md), Rule 11).

## The five workflows

| Workflow | File | Runs on |
|---|---|---|
| CI | [`ci.yml`](../.github/workflows/ci.yml) | every pull request, and every push to `main` |
| Record screenshots | [`record-screenshots.yml`](../.github/workflows/record-screenshots.yml) | pull requests that touch `app/`, `core/`, `*.gradle.kts`, `gradle/` or the workflow file itself; by hand |
| Release | [`release.yml`](../.github/workflows/release.yml) | a pushed `v*.*.*` tag |
| Play listing images | [`play-listing.yml`](../.github/workflows/play-listing.yml) | merges to `main` that change the screenshot references, the launcher icon, `distribution/listing/` or the workflow file itself; pull requests that change `distribution/listing/` or the workflow file itself; by hand |
| Maestro soak | [`maestro-soak.yml`](../.github/workflows/maestro-soak.yml) | by hand only |

## 1. From a branch to `main`

```mermaid
flowchart LR
  branch["Commits on a branch"] --> pr["Pull request"]
  pr --> ci["ci.yml<br/>test-and-build (required)<br/>release-smoke ×2 shards"]
  pr -->|"touches app, core or gradle files"| rec["record-screenshots.yml<br/>record: screenshot-references artifact"]
  rec -.->|"screen changed on purpose: copy the PNGs<br/>into app/src/test/screenshots/ and commit"| pr
  ci -->|"test-and-build green"| merge["Merge to main<br/>(protected: PRs only)"]
  merge --> cimain["ci.yml runs again on main"]
```

- `main` changes only through a pull request with `test-and-build` green: no force-push, no bypass
  ([ADR 0013](adr/0013-pr-only-main-and-release-environment.md)). `release-smoke` runs alongside it.
- **`test-and-build`**: the smoke shard-tag check (`.github/scripts/check-smoke-shards.sh`), `./gradlew test`, the
  debug APK, the release APK with R8 (unsigned), the Room schema unchanged (`git diff --exit-code app/schemas`),
  and the screens compared with `app/src/test/screenshots/` (`verifyRoborazziDebug`). On failure it uploads
  `screenshot-differences` and `test-reports`.
- **`release-smoke`**: 2 parallel shards (`smoke-1`, `smoke-2`) on separate runners with `fail-fast: false`. Each
  runs the R8 release APK signed with a throwaway key on an API 34 `pixel_6` emulator against the flows carrying
  its `smoke-N` tag (each flow in `.maestro/` has exactly one `smoke-N` tag in its header). It has no secrets, so
  Gemini, Drive and rate calls aren't exercised. Each shard uploads `maestro-output-smoke-1` or
  `maestro-output-smoke-2` ([ADR 0035](adr/0035-release-smoke-in-two-shards.md)).
- **`record`**: records the screenshot references on Linux and uploads them as `screenshot-references`. It never
  commits, because a push made with the workflow token wouldn't start CI again.
- A newer push to the same branch cancels the CI run in progress.

## 2. From a tag to Google Play

```mermaid
flowchart LR
  tag["Push tag vX.Y.Z"] --> rel["release (Prod)<br/>tests, signed APK and AAB,<br/>key check, GitHub Release"]
  rel --> play["play (Prod)<br/>AAB, mapping, release notes<br/>to Closed testing (alpha) as a draft"]
  play --> pimg["play-images (Prod)<br/>changed listing images<br/>sent for review, held"]
  play -.-> send["Owner: Send for review<br/>in Play Console"]
  send -.-> promote["Owner: promote to production"]
  pimg -.-> publish["Owner: publish the held<br/>listing changes"]
```

- All three jobs use the `Prod` environment, which only `v*.*.*` tags can use; the signing secrets live only there
  ([ADR 0013](adr/0013-pr-only-main-and-release-environment.md)). They are separate jobs so "Re-run failed jobs"
  retries only the part that failed, and the GitHub Release is out whatever happens to the Play uploads.
- **`release`**: turns the tag into versionName and versionCode (`.github/scripts/release-version.sh`, which refuses
  anything but plain `vMAJOR.MINOR.PATCH`), runs the tests, builds the signed APK and AAB from one commit, checks
  both carry the release key's SHA-1, and publishes the GitHub Release with the APK, the AAB, their `.sha256` files
  and the R8 mapping ([ADR 0017](adr/0017-google-play-distribution.md)). A re-run adds the files to the existing Release.
- **`play`**: checks `distribution/whatsnew/whatsnew-en-US` (not empty, ≤ 500 characters), takes the AAB and mapping
  from the GitHub Release, and uploads them to the Closed testing track `alpha` as a **draft**. Nothing reaches
  testers until the owner sends it for review ([ADR 0021](adr/0021-tags-upload-to-google-play-as-a-draft.md)).
- **`play-images`**: see 3b.

## 3a. Listing images from `main`

```mermaid
flowchart LR
  merge["Merge to main that changes screenshot<br/>references, the icon or distribution/listing/"] --> images["images<br/>emulator and Maestro flows:<br/>play-listing artifact"]
  images --> publish["publish<br/>keep PNGs that differ by 64 px or less,<br/>replace the listing-images branch"]
  publish --> upload{"upload (Listing)<br/>screens and icon same<br/>as the last vX.Y.Z tag?"}
  upload -->|"yes"| review["Changed images sent for review,<br/>held by Managed publishing"]
  upload -->|"no, or no tag yet"| wait["Skipped (green): the next<br/>tag's play-images sends them"]
```

- **`images`** builds five screenshots, the icon and the feature graphic from made-up data
  (`distribution/listing/`) into the `play-listing` artifact
  ([ADR 0025](adr/0025-play-listing-images-built-by-ci.md)). On a pull request only this job runs. The made-up data
  is restored from a seed backup made by `distribution/listing/make_seed.py` (ADR 0034).
- **`publish`** (`main` only) keeps the previous bytes of a PNG that differs by 64 pixels or less, then replaces the
  one-commit branch `listing-images` with a `SOURCE` file holding the `main` commit. The README's pictures link
  to that branch. Never edit or protect it.
- **`upload`** (`main` only, environment `Listing`) sends only the images that differ from Play's, and only when the
  screenshot references and launcher icon match the latest `v*.*.*` tag, so images of unreleased screens never go
  into review ([ADR 0028](adr/0028-listing-images-upload-from-main-when-screens-match-the-last-tag.md)). Changes go
  into review and Managed publishing holds them until the owner publishes
  ([ADR 0027](adr/0027-listing-images-sent-for-review-held-by-managed-publishing.md)).

## 3b. Listing images: catch-up and failures

```mermaid
flowchart TD
  tag["Tag vX.Y.Z: play-images"] --> match{"listing-images built from screens<br/>and icon that match this tag?"}
  match -->|"no, or no branch"| fix["Fails: run Play listing images on main,<br/>then re-run play-images"]
  match -->|"yes"| send["Changed images sent for review, held;<br/>nothing changed: nothing sent"]
  inreview["upload or play-images fails:<br/>Play has changes in review"] --> after["Wait until that review ends"]
  after --> rerun["Re-run the job; for upload,<br/>only on the newest run"]
  stale["upload fails: listing-images<br/>was replaced by a newer run"] --> newest["Re-run upload on that newer run"]
```

- The tag's `play-images` catches up on images that `main`'s `upload` skipped or that failed there
  ([ADR 0026](adr/0026-tags-upload-listing-images-held-for-review.md),
  [ADR 0028](adr/0028-listing-images-upload-from-main-when-screens-match-the-last-tag.md)). Never re-run `play`
  to send images.
- Both uploads commit with `changesInReviewBehavior=ERROR_IF_IN_REVIEW`, so they never cancel a review in progress,
  and both refuse to run unless the variable `PLAY_MANAGED_PUBLISHING` is `on`
  ([ADR 0027](adr/0027-listing-images-sent-for-review-held-by-managed-publishing.md)).
- Re-running an old run's `upload` would cancel a newer one, so re-run `upload` only on the newest
  Play listing images run.

## Jobs

| Workflow → job | Trigger | Environment and secrets | Output | ADR |
|---|---|---|---|---|
| CI → `test-and-build` | every PR, push to `main` | none | tests, debug and R8 builds, schema and screenshot checks (required check) | [0013](adr/0013-pr-only-main-and-release-environment.md) |
| CI → `release-smoke` | every PR, push to `main` | none (throwaway key) | Maestro flows on the R8 APK, 2 shards (smoke-1, smoke-2); `maestro-output-smoke-N` | [0035](adr/0035-release-smoke-in-two-shards.md) |
| Record screenshots → `record` | PRs touching app, core or gradle files; by hand | none | `screenshot-references` artifact | |
| Maestro soak → `soak` | by hand (`repeats`, `shards` 1/3/5, `flows`) | none | failures per flow in the summary; `maestro-soak-N` | |
| Release → `release` | `v*.*.*` tag | `Prod`: `RELEASE_*` | GitHub Release: APK, AAB, `.sha256`, mapping | [0013](adr/0013-pr-only-main-and-release-environment.md), [0017](adr/0017-google-play-distribution.md) |
| Release → `play` | after `release` | `Prod`: `PLAY_SERVICE_ACCOUNT_JSON` | AAB draft on Closed testing (`alpha`) | [0021](adr/0021-tags-upload-to-google-play-as-a-draft.md) |
| Release → `play-images` | after `release` and `play` | `Prod`: `PLAY_SERVICE_ACCOUNT_JSON`, `PLAY_MANAGED_PUBLISHING` | changed listing images, held | [0026](adr/0026-tags-upload-listing-images-held-for-review.md), [0027](adr/0027-listing-images-sent-for-review-held-by-managed-publishing.md) |
| Play listing images → `images` | see the workflow table | none | `play-listing` artifact (90 days) | [0025](adr/0025-play-listing-images-built-by-ci.md) |
| Play listing images → `publish` | after `images`, `main` only | workflow token (`contents: write`) | the `listing-images` branch | [0025](adr/0025-play-listing-images-built-by-ci.md) |
| Play listing images → `upload` | after `publish`, `main` only | `Listing`: `PLAY_SERVICE_ACCOUNT_JSON`, `PLAY_MANAGED_PUBLISHING` | changed listing images, held | [0028](adr/0028-listing-images-upload-from-main-when-screens-match-the-last-tag.md) |

## Where secrets live

- **`Prod`** (only `v*.*.*` tags): `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`,
  `RELEASE_KEY_PASSWORD`, `PLAY_SERVICE_ACCOUNT_JSON`, and the variable `PLAY_MANAGED_PUBLISHING`.
- **`Listing`** (only `main`): the same `PLAY_SERVICE_ACCOUNT_JSON` and `PLAY_MANAGED_PUBLISHING`. The Play service
  account can release only to testing tracks and edit the store listing.
- Every other job has no secrets, so pull requests (and forks) never see a key.

## Shared pieces

- [`.github/actions/smoke-apk`](../.github/actions/smoke-apk/action.yml): builds the R8 release APK, signs it with a
  throwaway key, installs Maestro and enables KVM. Used by `release-smoke`, `soak` and `images`; keep their emulator
  settings the same (API 34, `pixel_6`).
- [`.github/scripts/maestro-repeat.sh`](../.github/scripts/maestro-repeat.sh): runs the flows N times and tabulates
  failures; pushes the backup fixture that `restore-from-file.yaml` restores (ADR 0034). An optional 4th argument
  (`smoke-N`) passes `--include-tags` to Maestro so only that shard's flows run (used by `release-smoke`; omitted
  by the soak, which runs all flows). CI never retries a failed flow.
- [`.github/scripts/check-smoke-shards.sh`](../.github/scripts/check-smoke-shards.sh): checks that every top-level
  `.maestro/*.yaml` has exactly one `smoke-N` tag within the shard count and that no shard is empty. Runs in
  `test-and-build` (with 2 shards).
- [`.github/scripts/release-version.sh`](../.github/scripts/release-version.sh): tag to versionName and versionCode.
- [`.github/scripts/play-listing-images.py`](../.github/scripts/play-listing-images.py): uploads changed listing
  images to Play (used by `play-images` and `upload`).
- [`distribution/listing/`](../distribution/listing/README.md): the listing image tool and its Maestro flows.

## Manual steps

1. **A screen changed on purpose:** run or open "Record screenshots" on the PR, download `screenshot-references`,
   replace the contents of `app/src/test/screenshots/` with it (so PNGs of removed screens go) and commit. Never
   commit PNGs recorded on a Mac.
2. **Before a tag:** update `distribution/whatsnew/whatsnew-en-US` (≤ 500 characters), then push `vX.Y.Z`.
3. **After the tag:** in Play Console, send the Closed testing draft for review, later promote it to production, and
   publish held listing changes (Managed publishing).
4. **A missing secret:** add it to the environment the error names, then re-run only the failed job. Don't also
   upload by hand.
5. **"Changes in review":** wait until the review ends, then re-run the failed job; for `upload`, only on the
   newest Play listing images run.
6. **A flaky Maestro flow:** run "Maestro soak" from the Actions tab (or
   `gh workflow run maestro-soak.yml --ref <branch>`) instead of local loops, and fix the flow or the app.
