# 0021. Tags upload to Google Play as a draft

- Status: Superseded in part by 0026 (the service account's permission) and 0028 (where the key lives)
- Date: 2026-12-28

## Context
The app ships on Google Play and GitHub with one applicationId and one release key (ADR 0017). `release.yml` already
builds the signed AAB and publishes it on the GitHub Release, but the upload to Play was done by hand each time. The
closed test passed its first review on 2026-12-28, so releases will repeat, and a hand upload is easy to get wrong
(wrong file, no mapping file, forgotten release notes).

## Decision
- A `v*.*.*` tag uploads the signed AAB to Google Play's Closed testing track (`alpha`) as a **draft**, with
  `mapping.txt` as the deobfuscation file and the release notes from `distribution/whatsnew/whatsnew-en-US`. Play's
  limit is 500 characters; an over-long file fails the run.
- The upload uses a service account whose JSON key is the secret `PLAY_SERVICE_ACCOUNT_JSON`, plain JSON, only in the
  `Prod` environment (ADR 0013).
- In Play Console the service account has the app-level permission "Release apps to testing tracks" for Sumbook only:
  no production, no admin, no financial data.
- The owner still presses "Send for review" in Play Console. Promotion to production stays manual.
- The action is `r0adkll/upload-google-play`, pinned to a full commit SHA.
- The upload is a separate job (`play`) after the `release` job. It downloads the AAB and mapping from the GitHub
  Release just published, so "Re-run failed jobs" retries only the upload.
- A missing secret fails that job with a clear message, after the GitHub Release is already out.
- Each release updates `whatsnew-en-US`. Release notes go only in languages the Play listing has (en-US now); adding a
  listing language means adding `whatsnew-<locale>`.

## Alternatives considered
- fastlane supply. Works, but adds Ruby and a Gemfile for one upload. Rejected.
- Uploading straight to the track as completed. Rejected: no human check before review, and the service account would
  need production rights.
- Manual uploads. Rejected: error-prone.

## Consequences
- To retire or rotate the key: create a new key for the service account in Google Cloud, replace the secret in the
  `Prod` environment, then delete the old key. To stop automatic uploads, remove the secret (the job then fails with
  its message after the GitHub Release is published).
- A release note over 500 characters fails the `play` job, not the release; shorten the file and re-run the job.
- A stale `whatsnew-en-US` is uploaded as is. Updating it is part of each release.
- Retry a failed upload with "Re-run failed jobs". "Re-run all jobs" is also safe: Publish adds the files to the
  existing Release instead of failing.
- If Play says the version code is already used, the draft is probably already there: check Play Console → Closed
  testing. Never re-tag the same version.
- A new draft on `alpha` replaces an unsent draft, so don't leave a hand-made draft there when tagging.
- The pinned action SHA doesn't update itself; bump it on purpose.
