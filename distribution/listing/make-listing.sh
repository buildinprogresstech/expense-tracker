#!/usr/bin/env bash
# Makes the five Play listing screenshots from made-up data on a running emulator (ADR 0025).
# Usage: make-listing.sh [apk] [out-dir]   (out-dir defaults to distribution/listing/out)
# Refuses anything but an emulator: the flows wipe the app's data.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
apk="${1:-}"
out="${2:-$here/out}"
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_DISABLE_UPDATE_CHECK=true

[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = "1" ] || { echo "Not an emulator: refusing (the flows wipe the app's data)." >&2; exit 2; }

cleanup() {
  adb shell wm size reset || true
  adb shell am broadcast -a com.android.systemui.demo -e command exit >/dev/null || true
}
trap cleanup EXIT

mkdir -p "$out"
adb shell settings put global hide_error_dialogs 1
# Wait until a freshly booted emulator is idle before installing (as .github/scripts/maestro-repeat.sh does).
# Stock macOS has no `timeout`, so the wait is skipped there (the emulator is already up).
if command -v timeout >/dev/null 2>&1; then
  if ! timeout 120 adb shell am wait-for-broadcast-idle; then
    for _ in $(seq 60); do timeout 10 adb shell pm path android >/dev/null 2>&1 && break; sleep 2; done
  fi
fi
if [ -n "$apk" ]; then adb install -r "$apk"; fi

adb shell wm size 1080x2100
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 1000
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile hide
demo notifications -e visible false

read -r ym title < <(python3 -I -c 'import datetime as d; t=d.date.today().replace(day=1)-d.timedelta(days=1); print(t.strftime("%Y-%m"), t.strftime("%B %Y"))')
maestro_run() { maestro test --device "$ANDROID_SERIAL" "$@" </dev/null; }
flow() { maestro_run "$here/flows/$1.yaml"; }
shot() { adb exec-out screencap -p > "$out/screenshot-$1.png"; }
month() { maestro_run -e MONTH_TITLE="$title" "$here/flows/month.yaml"; }

flow setup

while IFS='|' read -r amount merchant cat day; do
  case "$amount" in ''|'#'*) continue ;; esac
  maestro_run -e AMOUNT="$amount" -e MERCHANT="$merchant" -e CAT="$cat" "$here/flows/add-a.yaml"
  adb shell -n input keyevent 123
  for _ in $(seq 14); do adb shell -n input keyevent 67; done
  adb shell -n input text "$ym-$day"
  flow add-b
done < "$here/expenses.txt"

flow set-budgets

month; shot 1
flow list; shot 2; flow back
month; flow pie; shot 3; flow bars
flow plan; shot 4; flow home
flow dark; month; shot 5

python3 -I - "$out" <<'PY'
import struct, sys
bad = 0
for i in range(1, 6):
    p = f"{sys.argv[1]}/screenshot-{i}.png"
    with open(p, "rb") as f:
        w, h = struct.unpack(">II", f.read(24)[16:24])
    if (w, h) != (1080, 2100):
        print(f"{p} is {w}x{h}, not 1080x2100", file=sys.stderr)
        bad = 1
sys.exit(bad)
PY
echo "Screenshots in $out"
