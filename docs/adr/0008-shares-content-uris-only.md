# 0008. Shares only accept `content://` from other apps

- Status: Accepted
- Date: 2026-12-05 (recorded after the fact; decided in commits a17d8e2, ce49b8d, c4d6292, 4abbfe2)

## Context
Receipts arrive through Android's share sheet. Copying a shared URI means this app reads whatever it points at. A
`file://` URI or a provider of this app's own could make it read its private files.

## Decision
Shares go to `ShareActivity` (no screen, own task, the only SEND target) instead of `MainActivity`, so a share into an
open app isn't dropped. `isShareableSource` in `core/ShareRules.kt` refuses:
- `file://` and any scheme other than `content`,
- this app's own authority: the package name or `package.`-prefixed, also behind a `userId@` prefix,
- a provider this app owns.

Another app's authority that merely starts with our name is allowed. An unknown type is refused.
The in-app picker uses the same check: `importUri` (`MainActivity.kt`), which `ShareActivity` also calls, and which accepts only images and PDFs.

## Alternatives considered
Not recorded.

## Consequences
- Shares are queued one after the other.
- `ShareTest` checks each refusal on its own.
