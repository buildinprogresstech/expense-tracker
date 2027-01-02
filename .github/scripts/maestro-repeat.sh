#!/usr/bin/env bash
# Changing this file? Update docs/pipeline.md in the same PR (AGENTS.md, Rule 11).
# Runs the Maestro flows N times on the emulator that is already running, one JUnit report per run,
# never stopping at the first failure. Writes a per-flow pass/fail table to $GITHUB_STEP_SUMMARY and
# exits 1 if any run failed. CI never retries a failed flow.
# android-emulator-runner runs each `script:` line as its own `sh -c`, so the loop has to live in a file
# and be called in one line.
# Usage: maestro-repeat.sh <repeats 1-20> <out-dir> [flows-path under .maestro, default .maestro] [shard tag smoke-N, default all flows]
set -uo pipefail

repeats="${1:-}"
out="${2:-}"
flows="${3:-.maestro}"
tag="${4:-}"

if ! [[ "$repeats" =~ ^[0-9]+$ ]] || ((10#$repeats < 1 || 10#$repeats > 20)); then
  echo "repeats must be an integer from 1 to 20" >&2
  exit 2
fi
if [[ -z "$out" ]]; then
  echo "an output directory is required" >&2
  exit 2
fi
if ! [[ "$flows" =~ ^\.maestro(/[A-Za-z0-9._-]+)*$ ]] || [[ "$flows" == *..* ]]; then
  echo "flows must be a path under .maestro" >&2
  exit 2
fi
if [[ -n "$tag" ]] && ! [[ "$tag" =~ ^smoke-[0-9]+$ ]]; then
  echo "tag must be smoke-N" >&2
  exit 2
fi
repeats=$((10#$repeats))
apk="${RUNNER_TEMP:?}/smoke/app.apk"
mkdir -p "$out"

adb shell settings put global hide_error_dialogs 1

# Wait until the emulator is idle before installing; fall back to waiting for the package manager.
if ! timeout 120 adb shell am wait-for-broadcast-idle; then
  echo "wait-for-broadcast-idle failed or timed out; waiting for the package manager instead"
  for _ in $(seq 1 60); do
    timeout 10 adb shell pm path android >/dev/null 2>&1 && break
    sleep 2
  done
fi

timeout 300 adb install "$apk" || exit 1

# The fixture restored by .maestro/restore-from-file.yaml (ADR 0034).
adb push core/src/test/resources/backup-v5-seed.json.gz /sdcard/Download/sumslip-backup-test.json.gz || exit 1
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/sumslip-backup-test.json.gz >/dev/null || true

failed_runs=0
declare -a rcs
tag_args=()
if [[ -n "$tag" ]]; then
  tag_args=(--include-tags "$tag")
fi
for i in $(seq 1 "$repeats"); do
  echo "=== Maestro run $i of $repeats ==="
  maestro test ${tag_args[@]+"${tag_args[@]}"} --format junit --output "$out/junit-$i.xml" --test-output-dir "$out/run-$i" "$flows"
  rc=$?
  rcs[i]=$rc
  if [[ $rc -ne 0 ]]; then
    failed_runs=$((failed_runs + 1))
    echo "run $i failed (exit $rc)"
  fi
  # A run that produced no report counts as failed even if maestro exited 0.
  [[ -s "$out/junit-$i.xml" ]] || { [[ $rc -ne 0 ]] || failed_runs=$((failed_runs + 1)); }
done

summary="${GITHUB_STEP_SUMMARY:-/dev/null}"
missing_file="$out/missing.count"
rm -f "$missing_file"
# Missing is counted against the runs that produced a report (a run with none is listed below the table).
reports=0
for i in $(seq 1 "$repeats"); do [[ -s "$out/junit-$i.xml" ]] && reports=$((reports + 1)); done
{
  echo "### Maestro: $repeats run(s) of \`$flows\`${tag:+ (tag \`$tag\`)}"
  echo
  echo "| Flow | Runs | Missing | Failures | First failure |"
  echo "|---|---|---|---|---|"
  # One line per testcase: run<TAB>name<TAB>message ("" when it passed).
  # Missing = runs whose report lacks that flow; it counts as a failure.
  for i in $(seq 1 "$repeats"); do
    f="$out/junit-$i.xml"
    [[ -s "$f" ]] || continue
    # RS="<" splits the XML at every tag (portable: no GNU sed); each record is rebuilt as "<tag...".
    awk -v run="$i" -v RS="<" '
      function attr(s, k,   m) {
        # The space before k keeps name= from matching inside classname=.
        if (match(s, "[ \t\n]" k "=\"[^\"]*\"")) { m = substr(s, RSTART + 1 + length(k) + 2, RLENGTH - 1 - length(k) - 3); return m }
        return ""
      }
      NR == 1 { next }
      { $0 = "<" $0 }
      /^<testcase[ \t\n]/ { if (name != "") print run "\t" name "\t" msg; name = attr($0, "name"); msg = ""; infail = 0 }
      /^<failure/ { m = attr($0, "message"); msg = (m == "" ? "failed" : m); infail = (m == "" && $0 !~ /\/>/)
        if (infail) { t = $0; sub(/^[^>]*>/, "", t); gsub(/^[ \t\n]+|[ \t\n]+$/, "", t); if (t != "") { msg = t; infail = 0 } } }
      /^<\/failure>/ { infail = 0 }
      /^<\/testcase>/ { print run "\t" name "\t" msg; name = ""; msg = "" }
      /^<testcase[^>]*\/>/ { print run "\t" name "\t"; name = ""; msg = "" }
      END { if (name != "") print run "\t" name "\t" msg }
    ' "$f"
  done | awk -F'\t' -v total="$reports" -v mf="$missing_file" '
    !seen[$2]++ { order[++n] = $2 }
    { runs[$2]++; if ($3 != "") { fails[$2]++; if (first[$2] == "") first[$2] = "run " $1 ": " $3 } }
    END {
      for (k = 1; k <= n; k++) {
        f = order[k]; miss = total - runs[f]; allmiss += miss
        m = first[f]
        if (m == "" && miss > 0) m = "not in " miss " report(s)"
        gsub(/\|/, "\\|", m); gsub(/\r/, "", m)
        print "| " f " | " runs[f] " | " miss " | " fails[f] + miss " | " m " |"
      }
      print allmiss + 0 > mf
    }'
  for i in $(seq 1 "$repeats"); do
    [[ -s "$out/junit-$i.xml" ]] || echo "- run $i: no JUnit report (exit ${rcs[i]})"
  done
  echo
  echo "Failed runs: $failed_runs of $repeats"
} | tee -a "$summary"

# A flow missing from a report is a failure even if maestro exited 0.
missing=0
[[ -s "$missing_file" ]] && read -r missing <"$missing_file"
[[ $failed_runs -eq 0 && ${missing:-0} -eq 0 ]]
