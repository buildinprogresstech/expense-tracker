#!/usr/bin/env bash
# Changing this file? Update docs/pipeline.md in the same PR (AGENTS.md, Rule 11).
# Checks that every top-level .maestro flow carries exactly one smoke-N tag picking its release-smoke
# shard, with N between 1 and shards; a shard with no flows also fails.
# Usage: check-smoke-shards.sh [shards, default 2]
set -euo pipefail

shards="${1:-2}"

if ! [[ "$shards" =~ ^[0-9]+$ ]] || (( 10#$shards < 1 || 10#$shards > 9 )); then
  echo "shards must be an integer from 1 to 9" >&2
  exit 2
fi
shards=$((10#$shards))

failed=0

for f in .maestro/*.yaml; do
  header=$(sed '/^---$/q' "$f")
  nums=$(printf '%s\n' "$header" | sed -n 's/^  - smoke-\([0-9][0-9]*\)$/\1/p')
  count=0
  n=0
  for v in $nums; do
    count=$((count + 1))
    n=$((10#$v))
  done
  if (( count != 1 || n < 1 || n > shards )); then
    echo "$f: needs exactly one smoke-1..smoke-$shards tag"
    failed=1
    continue
  fi
  name=$(basename "$f" .yaml)
  var="flows_$n"
  current="${!var:-}"
  printf -v "$var" '%s' "${current:+$current }$name"
done

for (( s = 1; s <= shards; s++ )); do
  var="flows_$s"
  flows="${!var:-}"
  if [[ -z "$flows" ]]; then
    echo "smoke-$s has no flows"
    failed=1
  fi
done

if (( failed != 0 )); then
  exit 1
fi

for (( s = 1; s <= shards; s++ )); do
  var="flows_$s"
  echo "smoke-$s: ${!var}"
done
