# 0035. The release smoke test runs in two parallel shards picked by flow tags

- Status: Accepted
- Date: 2027-01-01

## Context
The PR wait is set by `release-smoke`: one emulator runs every `.maestro` flow in turn (5:37 of flows on
2027-01-01, plus ~2:30 of APK build and emulator boot; ~8.5–10 min), while `test-and-build` takes ~3 min.
Every flow starts with `clearState`, so flows don't depend on each other. A public-repo `ubuntu-latest`
runner has 4 vCPU and the emulator uses 2 cores. CI never retries a flow.

## Decision
- `release-smoke` is a matrix of 2 jobs (`smoke-1`, `smoke-2`) on separate runners with the same emulator
  settings as today (API 34, `pixel_6`) and `fail-fast: false`.
- Each `.maestro` flow has exactly one `smoke-N` tag in its header; a shard runs
  `maestro test --include-tags smoke-N .maestro` through `maestro-repeat.sh`.
- `check-smoke-shards.sh` in the required `test-and-build` fails an untagged or mistagged flow and an empty
  shard.
- Local `maestro test .maestro` and the Maestro soak run every flow.
- Flows are balanced by hand from the JUnit times; the shard count is the same in the matrix and the check
  step.

## Alternatives considered
- Two emulators on one runner with Maestro's `--shard-split` (4 vCPU for two 2-core emulators plus two Maestro
  JVMs: slower, flakier waits, and the soak wouldn't measure that setup).
- Three shards (~1 more minute saved for ~2.5 min of fixed setup per shard).
- Round-robin by file name (no tags to keep, but about a minute out of balance and it reshuffles when a flow
  is added).
- One subfolder per shard (changes `maestro test .maestro` and the soak's `flows` input).
- Only speeding up flows (no single flow is slow enough to matter).

## Consequences
- A PR waits about 6 min instead of 9–10; the smoke test uses two runners (free on a public repository).
- The checks are named `release-smoke (smoke-1)` and `release-smoke (smoke-2)`, with artifacts
  `maestro-output-smoke-N`, and neither is required (ADR 0013 unchanged).
- A new flow needs a tag, and the shards need re-balancing when flow times drift.
