# Architecture decisions

Architecture decisions for this app. [AGENTS.md](../../AGENTS.md) lists each as a one-line rule; the ADR holds the
reasons. Agree a change with the maintainer before writing an ADR that supersedes one. Accepted ADRs are never edited,
except to set "Superseded by NNNN".

ADRs 0001–0011 were written after the fact (2026-12-05), from the code, the commits and the plans the decisions came
from. They say "Not recorded" where the alternatives weren't written down at the time.

## Adding one

Copy [0000-template.md](0000-template.md), take the next number, name the file `NNNN-kebab-case-title.md`, and in the
same commit add a row below and a line to "Lasting decisions" in AGENTS.md.

## Index

| Number | Title | Status |
|---|---|---|
| [0001](0001-phone-only-room-and-core.md) | Phone-only: data in Room on the device, rules in `:core` | Accepted |
| [0002](0002-gemini-key-in-keystore.md) | Receipts read with the user's own Gemini key, kept in the Android Keystore | Accepted |
| [0003](0003-receipt-files-in-gallery.md) | Receipt files live in the gallery and are never backed up | Accepted |
| [0004](0004-backups-on-drive.md) | Backups: own gzipped JSON format on the user's Drive, 7 kept | Accepted |
| [0005](0005-google-sign-in-no-secret.md) | Google sign-in through Play services' authorization API, no secret in the app | Accepted |
| [0006](0006-foreign-expenses-home-amount.md) | Foreign expenses keep their own amount and currency; totals use a home amount | Accepted |
| [0007](0007-region-values-are-settings.md) | Region-specific values are settings, not constants | Accepted |
| [0008](0008-shares-content-uris-only.md) | Shares only accept `content://` from other apps | Accepted |
| [0009](0009-split-receipt-rows.md) | Split receipts are extra rows with id `<fileId>~<category slug>` | Accepted |
| [0010](0010-category-rules.md) | Category rules | Accepted |
| [0011](0011-n8n-history-imported-once.md) | The old n8n history was imported once; receipt files from that time were not kept | Accepted |
| [0012](0012-monthly-budgets-per-category.md) | Monthly budgets: one amount per category, edited in Settings | Superseded by 0024 |
| [0013](0013-pr-only-main-and-release-environment.md) | `main` changes only through PRs with CI green; release signing secrets only in the `Prod` environment | Accepted |
| [0014](0014-gemini-model-and-usage.md) | The Gemini model is a setting; this phone's usage is counted and a daily limit pauses reading | Accepted |
| [0015](0015-category-emoji-and-gemini-hint.md) | A category has an emoji from a curated list and an optional hint for Gemini, both backed up | Accepted |
| [0016](0016-gemini-default-and-retired-models.md) | Gemini default is 3.5 Flash-Lite; retired models are replaced when settings are read | Accepted |
| [0017](0017-google-play-distribution.md) | Distributed on Google Play and GitHub; Play App Signing with the existing release key | Accepted |
| [0018](0018-find-older-receipts-folder-grant.md) | Find older receipts asks for folder access to Pictures/Expenses and Documents/Expenses instead of using the photo picker | Accepted |
| [0019](0019-theme-is-a-phone-setting.md) | The theme (System/Light/Dark) is a phone-only setting applied with UiModeManager | Accepted |
| [0020](0020-app-name-sumbook.md) | The app is called Sumbook; the applicationId, receipt folders and Drive folder keep the old name | Superseded by 0022 |
| [0021](0021-tags-upload-to-google-play-as-a-draft.md) | A release tag uploads the AAB to Google Play's Closed testing track as a draft; the owner sends it for review | Superseded in part by 0026, 0028 |
| [0022](0022-app-name-sumslip.md) | The app is called Sumslip; the applicationId, receipt folders and Drive folder keep the old name | Accepted |
| [0023](0023-donations-outside-google-play.md) | Donations are offered outside Google Play only: a support page, and an in-app link hidden when Play installed the app | Accepted |
| [0024](0024-budget-plan-groups-income-yearly.md) | Budget plan: groups, monthly income, monthly or yearly amounts | Superseded in part by 0030, 0032 |
| [0025](0025-play-listing-images-built-by-ci.md) | Play listing images are built by CI from made-up data, published to the listing-images branch and shown in the README | Accepted |
| [0026](0026-tags-upload-listing-images-held-for-review.md) | A release tag also uploads changed listing images to Play, held until the owner sends them for review | Superseded in part by 0027, 0028 |
| [0027](0027-listing-images-sent-for-review-held-by-managed-publishing.md) | Listing images are sent for review on upload and held by Managed publishing, which the owner confirms with `PLAY_MANAGED_PUBLISHING` | Superseded in part by 0028 |
| [0028](0028-listing-images-upload-from-main-when-screens-match-the-last-tag.md) | Listing images upload from main after the listing build when the screens match the last release tag, from the main-only Listing environment | Accepted |
| [0029](0029-budget-review.md) | Budget review: over-budget suggestions paid for from under-spent categories, a backed-up threshold, phone-only Keep | Accepted |
| [0030](0030-budget-lines.md) | Budget lines: a category's budget can be split into monthly or yearly lines; the review adjusts it with an Adjustment line | Superseded in part by 0031, 0036 |
| [0031](0031-budget-line-period-from-ordinary-lines.md) | A lined budget's period comes from its ordinary lines; the Adjustment counts × 12 or ÷ 12 in that period | Accepted |
| [0032](0032-bottom-bar-home-and-planner-tabs.md) | Bottom bar: Home and Planner tabs, a raised ＋ Add with the Add sheet, kept tab state, threshold on the Planner | Superseded in part by 0036 |
| [0033](0033-settings-as-a-list-of-pages.md) | Settings is a grouped list of rows with summaries, each opening its own page | Accepted |
| [0034](0034-backup-to-a-file.md) | Backups can also be saved to and restored from a file the user picks; the listing data is seeded this way | Accepted |
| [0035](0035-release-smoke-in-two-shards.md) | CI's release smoke test runs the Maestro flows in two parallel shards picked by a tag in each flow | Accepted |
| [0036](0036-planner-read-first-with-category-sheet.md) | Planner: a plan you read, edited per category in a sheet; lines are called items | Accepted |
