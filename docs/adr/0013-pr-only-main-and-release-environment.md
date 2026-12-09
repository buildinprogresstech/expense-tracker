# 0013. `main` changes only through PRs; release signing secrets only in the `Prod` environment

- Status: Accepted
- Date: 2026-12-09

## Context

The repo is public and has one maintainer. Signed APKs are published when a `v*.*.*` tag is pushed (roadmap step 10).
Until now `main` had no protection, and the signing secrets were repo-level, so any workflow on any branch could read
them. The Google OAuth client is registered to the release key's SHA-1 (ADR 0005), so the key must not leak and
release tags must not move.

## Decision

- `main` changes only through a pull request whose `test-and-build` check (GitHub Actions) has passed. No approvals
  are required, and nobody can bypass it. `main` can't be force-pushed or deleted.
- `v*` tags can't be moved or deleted.
- Release signing secrets (`RELEASE_*`) live only in the `Prod` environment, which only `v*.*.*` tags can deploy to.
  `release.yml`'s job uses `environment: Prod`.
- These are GitHub rulesets ("Protect main", "Protect release tags") and environment settings, not files in the repo.

## Alternatives considered

- Required approving reviews: a solo maintainer can't approve their own PR.
- Only blocking force-push: CI would not gate `main`.
- Repo-level secrets: any workflow could read them.
- A required reviewer on `Prod`: an extra click per release, little gain with one maintainer.

## Consequences

- Direct pushes to `main` are refused, and agents work on a branch and open a PR.
- A failed release is fixed by re-running the job, not by moving the tag.
- Test tags can't be cleaned up, so don't push any.
- Fork PRs still run CI with no secrets and a read-only token (`pull_request`, `contents: read`).
