#!/usr/bin/env bash
# Changing this file? Update docs/pipeline.md in the same PR (AGENTS.md, Rule 11).
# Turns a release tag into the app's version: "v1.2.3" -> name=1.2.3, code=10203. Prints "name=..." and "code=..."
# lines (for $GITHUB_OUTPUT) and exits 1 with a message for anything else, so a tag name can never reach a shell.
set -euo pipefail

tag="${1:-}"
if [[ ! "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
  echo "Tag '$tag' isn't vMAJOR.MINOR.PATCH with plain numbers (no pre-release suffix)." >&2
  exit 1
fi
major=$((10#${BASH_REMATCH[1]})) minor=$((10#${BASH_REMATCH[2]})) patch=$((10#${BASH_REMATCH[3]}))
if ((minor > 99 || patch > 99 || major > 200)); then
  echo "Tag '$tag': minor and patch must be 0-99 and major at most 200, or version codes would collide or overflow." >&2
  exit 1
fi
echo "name=$major.$minor.$patch"
echo "code=$((major * 10000 + minor * 100 + patch))"
