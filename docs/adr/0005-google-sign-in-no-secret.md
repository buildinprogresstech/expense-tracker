# 0005. Google sign-in through Play services' authorization API, no secret in the app

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commit e0a0903)

## Context
Drive backups (ADR 0004) need an access token. A client secret can't be kept secret inside an APK.

## Decision
`DriveAuth.kt` gets the `drive.file` token through Google Play services' authorization API. Google matches the app by
package name and signing key through an Android OAuth client in Google Cloud, so no secret is in the app.

## Alternatives considered
Not recorded.

## Consequences
- The applicationId `io.github.buildinprogresstech.expenses` and the release signing key must never change: updates and
  the OAuth client (which holds the key's SHA-1) depend on them. Release signing is in `release.yml`.
- Added 2026-12-06: a Drive 401 invalidates the token and retries once; a second 401, or a 403 with reason `insufficientPermissions`/`authError`, means "sign in again" (`DriveSignInNeeded`, Settings → Backups → Reconnect). No secret is involved.
