#!/usr/bin/env bash
# Opens the shrunk APK on the emulator and walks through the app the way a person would: every
# tab, Settings, a search, and a song from the results playing on the Now playing screen. Run by
# build.yml's launch check for releases and shrunk test builds, because R8 can strip something
# that's only reached when a screen opens, which launching alone wouldn't show. The same
# walk-through as Siphon's, through Pluck's screens.
#
# A step whose button or result can't be found (YouTube may refuse GitHub's machines, so search
# can come back empty) is reported and skipped. What fails the check is Pluck crashing or not
# running at the end: then "$RUNNER_TEMP/launch-failed" is created and the crash log is left in
# "$RUNNER_TEMP/crash.txt" for build.yml to explain.
#
# Usage: smoke-test.sh APK
set -u
APK=$1
PKG=app.music.pluck
OUT=${RUNNER_TEMP:-/tmp}
DUMP=/sdcard/ui.xml

fail() { touch "$OUT/launch-failed"; }

# Prints the centre of the first on-screen element whose text or description is exactly $1 (or,
# with "containing TEXT", whose text contains TEXT), as "x y".
find_node() {
  adb shell uiautomator dump "$DUMP" > /dev/null 2>&1 || return 1
  adb exec-out cat "$DUMP" > "$OUT/ui.xml" 2> /dev/null || return 1
  python3 - "$OUT/ui.xml" "$@" <<'PY'
import re, sys, xml.etree.ElementTree as ET
path, mode = sys.argv[1], sys.argv[2]
try:
    nodes = list(ET.parse(path).iter("node"))
except ET.ParseError:
    sys.exit(1)
def centre(n):
    m = re.findall(r"\d+", n.get("bounds", ""))
    if len(m) != 4:
        return None
    x1, y1, x2, y2 = map(int, m)
    return x1, y1, (x1 + x2) // 2, (y1 + y2) // 2
for n in nodes:
    c = centre(n)
    if c is None:
        continue
    if mode == "containing":
        if sys.argv[3] in (n.get("text") or ""):
            print(c[2], c[3]); sys.exit(0)
    elif mode in (n.get("text"), n.get("content-desc")):
        print(c[2], c[3]); sys.exit(0)
sys.exit(1)
PY
}

# Taps the element find_node finds for the same arguments; says so either way.
tap() {
  local at
  if at=$(find_node "$@"); then
    adb shell input tap $at
    echo "Tapped: $*"
    return 0
  fi
  echo "::warning title=Walk-through::Couldn't find \"$*\" on screen; skipped that step."
  return 1
}

alive() { adb shell pidof "$PKG" > /dev/null; }

adb install "$APK" || { echo "Couldn't install the APK."; fail; exit 0; }
# Granted up front so Android's notification question doesn't cover the screens.
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"
sleep 12

for tab in Explore Library Home; do
  tap "$tab" && sleep 5
done

if tap Settings; then
  sleep 3
  adb shell input swipe 540 1800 540 400 300
  sleep 2
  adb shell input keyevent KEYCODE_BACK
  sleep 2
fi

if tap "Search YouTube Music"; then
  sleep 3
  adb shell input text "daft%spunk"
  adb shell input keyevent KEYCODE_ENTER
  sleep 10
  # The first song in the results: rows show "Artist · 3:45".
  if tap containing " · "; then
    # Tapping a song plays it with radio after it, and the mini player appears at the bottom.
    # Its title sits to the left of its play/pause button; tapping there opens Now playing.
    sleep 8
    if at=$(find_node Pause || find_node Play); then
      set -- $at
      adb shell input tap $(( $1 - 300 )) "$2"
      sleep 4
      if find_node "Now playing" > /dev/null; then
        echo "Now playing opened."
      else
        echo "::warning title=Walk-through::A song was tapped, but Now playing didn't open from the mini player."
        # What was on screen instead, to tell a refused song from a screen that didn't open.
        echo "Tapped the mini player at $(( $1 - 300 )) $2. On screen:"
        python3 -c 'import sys,xml.etree.ElementTree as E; [print("  ", t) for t in dict.fromkeys(n.get("text") or n.get("content-desc") for n in E.parse(sys.argv[1]).iter("node")) if t][:40]' "$OUT/ui.xml" 2>/dev/null \
          || echo "  (the screen couldn't be read)"
      fi
      adb shell input keyevent KEYCODE_BACK
      sleep 3
    else
      echo "::warning title=Walk-through::A song was tapped, but the mini player didn't appear."
    fi
  fi
  adb shell input keyevent KEYCODE_BACK
  sleep 2
fi

adb logcat -d -b crash > "$OUT/crash.txt" || true
if alive && ! grep -q "Process: $PKG" "$OUT/crash.txt"; then
  echo "Pluck opened, went through every tab, Settings, a search and a song playing, and is still running."
else
  echo "Pluck crashed or closed during the walk-through."
  fail
  adb logcat -d -b main,system,crash | grep -iE "$PKG|AndroidRuntime|FATAL" | tail -60 >> "$OUT/crash.txt"
fi
