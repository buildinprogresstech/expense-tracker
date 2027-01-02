# Play listing images

Made-up data only (Rule 5): no real receipts, no Gemini key. See ADR 0025, ADR 0026, ADR 0027 and ADR 0028.

| File | Makes |
| --- | --- |
| `make-listing.sh` | `screenshot-1..5.png` (1080×2100) by driving a running **emulator** with the Maestro flows in `flows/`, after restoring a backup of the made-up expenses in `expenses.txt` and their budgets made by `make_seed.py` (ADR 0034) |
| `make_seed.py` | the seed backup (`sumslip-backup-listing.json.gz`, v5, last month's dates) that `make-listing.sh` restores; also the test fixture `core/src/test/resources/backup-v5-seed.json.gz` with `--today 2027-01-15` |
| `icon.py` | `icon-512.png` from the launcher foreground |
| `feature.py` | `feature-1024x500.png` (reads "Sumslip") |

## When CI runs

`.github/workflows/play-listing.yml` runs after a merge to `main` that changes `app/src/test/screenshots/**`,
`app/src/main/res/mipmap-*/**`, `distribution/listing/**` or the workflow; on PRs that change the tool (images only,
no publishing); and by hand. The 7 PNGs become the artifact `play-listing` (90 days). On `main` they also replace the
one-commit branch `listing-images` (with a `SOURCE` file), keeping the previous bytes for PNGs that differ by at most
64 pixels. On `main` the `upload` job then sends changed images to Play when the screens match the last release tag,
held by Managed publishing. The `play-listing` artifact holds the raw build and `listing-images` the stabilised set;
the repo README's pictures link to the branch. Never edit or protect the branch.

## Run it locally

Emulator only: the script refuses a real phone, because every flow starts by wiping the app's data.

```bash
./gradlew installDebug
distribution/listing/make-listing.sh [apk] [out-dir]    # out-dir defaults to distribution/listing/out/
python3 distribution/listing/icon.py app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.webp out/icon-512.png
python3 distribution/listing/feature.py out/icon-512.png <bold.ttf> <regular.ttf> out/feature-1024x500.png
```

It sets the screen to 1080×2100 and the status bar to demo mode, and resets both when it exits.

## Release tags

A `v*.*.*` tag's `play-images` job uploads the images that changed to Play and sends them for review; Managed publishing
holds them until the owner publishes (ADR 0026, ADR 0027). It also catches up on images `main`'s `upload` skipped or
failed (ADR 0028). After fixing a flow here, merge: `upload` sends the changed images when the screens match the last
release tag, otherwise the next tag's `play-images` does. If `upload` fails because changes are in review, re-run it
after the review, and only on the newest run. Never re-run `play` for images. A fix that needs a screen change is a new release.
