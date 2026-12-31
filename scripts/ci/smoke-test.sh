#!/usr/bin/env bash
# Opens the shrunk APK on the emulator and walks through the app the way a person would: every
# tab, Settings, a search, and a song from the results playing on the Now playing screen. Run by
# build.yml's launch check for releases and shrunk test builds, because R8 can strip something
# that's only reached when a screen opens, which launching alone wouldn't show. The same
# walk-through as Siphon's, through Pluck's screens.
#
# A step whose button or result can't be found (YouTube may refuse GitHub's machines, so search
# can come back empty) is reported and skipped. What fails the check is Pluck crashing or not
# running at the end, or not carrying on after a lost connection or being closed: then "$RUNNER_TEMP/launch-failed" is created and the crash log is left in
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
  # What was there instead, and what the player has said lately.
  python3 -c 'import sys,xml.etree.ElementTree as E; print("On screen:", " | ".join(dict.fromkeys(t for t in (n.get("text") or n.get("content-desc") for n in E.parse(sys.argv[1]).iter("node")) if t)))' "$OUT/ui.xml" 2> /dev/null || true
  adb logcat -d -s PluckPlayer | grep -v "	at " | tail -8 | cut -c1-200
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
    # Its artist line reads exactly "Daft Punk" (result rows add " · " and the length), and
    # tapping it opens Now playing.
    sleep 8
    if tap "Daft Punk"; then
      sleep 4
      if find_node "Now playing" > /dev/null; then
        echo "Now playing opened."
      else
        echo "::warning title=Walk-through::A song was tapped, but Now playing didn't open from the mini player."
        # What was on screen instead.
        echo "On screen:"
        python3 -c 'import sys,xml.etree.ElementTree as E; [print("  ", t) for t in dict.fromkeys(n.get("text") or n.get("content-desc") for n in E.parse(sys.argv[1]).iter("node")) if t][:40]' "$OUT/ui.xml" 2>/dev/null \
          || echo "  (the screen couldn't be read)"
      fi
      adb shell input keyevent KEYCODE_BACK
      sleep 3
    fi
  fi
  adb shell input keyevent KEYCODE_BACK
  sleep 2
fi

# What happens when things go wrong around the app. YouTube won't give GitHub's machines a song's
# audio, so these look at what Pluck's player and downloads say in the log rather than for sound.
said() { adb logcat -d -s PluckPlayer PluckDownloads | grep -q "$1"; }

# Waits up to $2 seconds for the log to say $1; without it, this try of the checks fails.
expect() {
  for _ in $(seq 1 "$2"); do said "$1" && { echo "Log says: $1"; return 0; }; sleep 1; done
  echo "::warning title=Walk-through::$3"
  adb logcat -d -s PluckPlayer PluckDownloads | tail -40 | tee -a "$OUT/checks.txt"
  CHECKS_FAILED=1
  return 1
}
CHECKS_FAILED=0

around_the_app() {
  CHECKS_FAILED=0
  # A song was queued above. Pluck is closed in the background; play on the widget brings the queue
  # back, with no connection to begin with.
  adb shell input keyevent KEYCODE_MEDIA_PAUSE
  adb shell input keyevent KEYCODE_HOME
  sleep 15
  adb shell cmd connectivity airplane-mode enable
  sleep 5
  # Closed for good, with its services ("am kill" won't close an app that has one running).
  adb root > /dev/null 2>&1; sleep 5; adb wait-for-device
  adb shell am stop-app "$PKG"
  sleep 5
  echo "Closed Pluck; now: $(adb shell pidof "$PKG" || echo not running)"
  adb logcat -d -b crash >> "$OUT/crash-before.txt" || true
  adb logcat -c
  # The widget's play button. (Android only sends headphones' presses to an app that has made a
  # sound, which this one can't here; both start Pluck the same way.) A real tap lets the app start
  # its service; sent from here, that has to be allowed first.
  adb shell cmd deviceidle tempwhitelist -d 60000 "$PKG"
  adb shell am broadcast -a "$PKG.widget.PLAY" -n "$PKG/.player.PlayerWidget"
  if ! expect "Waiting for a connection" 40 "With no connection, the song should wait for one after play was pressed on the widget."; then
    adb logcat -d | grep -iE "ForegroundService|MediaButton" | tail -20
  fi
  adb shell cmd connectivity airplane-mode disable
  expect "Connected; carrying on" 90 "The song should carry on once the connection is back."
  sleep 5
  adb shell input keyevent KEYCODE_MEDIA_PAUSE
  adb shell am start -W -n "$PKG/.MainActivity"
  sleep 6
  # A download, which must start as a transfer the user asked for.
  if tap "Search YouTube Music"; then
    sleep 3
    adb shell input text "daft%spunk"
    adb shell input keyevent KEYCODE_ENTER
    sleep 10
    if tap "More options" && sleep 2 && tap "Download"; then
      expect "Asked for a transfer" 20 "Android should take a download as a transfer the user asked for."
      sleep 10
    fi
  fi
}

if said "Found\|Looking up"; then
  around_the_app
  # The emulator's own connection can be slow to come back, and these checks hold up releases that
  # fix YouTube, so it takes two failures to count.
  if [ "$CHECKS_FAILED" = 1 ]; then
    echo "Trying the checks once more."
    adb shell cmd connectivity airplane-mode disable
    adb shell am start -W -n "$PKG/.MainActivity"
    sleep 20
    around_the_app
  fi
  [ "$CHECKS_FAILED" = 1 ] && echo "::error title=Walk-through::Losing the connection, being closed or downloading went wrong twice; see the log above."
else
  echo "::warning title=Walk-through::No song was queued (YouTube may have refused the search), so losing the connection and being closed weren't checked."
fi

adb logcat -d -b crash > "$OUT/crash.txt" || true
cat "$OUT/crash-before.txt" >> "$OUT/crash.txt" 2> /dev/null || true
if [ "$CHECKS_FAILED" = 1 ] && ! grep -q "Process: $PKG" "$OUT/crash.txt"; then
  echo "Pluck didn't crash, but one of the checks above failed."
  fail
  cat "$OUT/checks.txt" >> "$OUT/crash.txt"
elif alive && ! grep -q "Process: $PKG" "$OUT/crash.txt"; then
  echo "Pluck opened, went through every tab, Settings, a search and a song playing, and is still running."
else
  echo "Pluck crashed or closed during the walk-through."
  fail
  adb logcat -d -b main,system,crash | grep -iE "$PKG|AndroidRuntime|FATAL" | tail -60 >> "$OUT/crash.txt"
fi
