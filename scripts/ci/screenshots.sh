#!/usr/bin/env bash
# Takes the store screenshots of Pluck on an Android emulator, run by the Screenshots workflow:
# each main screen, saved as a numbered PNG in "$RUNNER_TEMP/shots". Everything shown comes from
# YouTube at the time of the run, and YouTube may refuse GitHub's machines, so the pictures are
# checked by eye before they're kept. A step whose button can't be found is reported and skipped.
#
# Usage: screenshots.sh APK
set -u
APK=$1
OUT=${RUNNER_TEMP:-/tmp}/shots
mkdir -p "$OUT"
DUMP=/sdcard/ui.xml
N=0

# Prints the centre of the first on-screen element whose text or description is exactly $1, as
# "x y". With "containing TEXT", one whose text contains TEXT; with "below TEXT", the first text
# under the one that says TEXT. NTH=2 before it means the second match, and so on.
find_node() {
  adb shell uiautomator dump "$DUMP" > /dev/null 2>&1 || return 1
  adb exec-out cat "$DUMP" > "$OUT/ui.xml" 2> /dev/null || return 1
  python3 - "$OUT/ui.xml" "$@" <<'PY'
import os, re, sys, xml.etree.ElementTree as ET
path, mode = sys.argv[1], sys.argv[2]
try:
    nodes = list(ET.parse(path).iter("node"))
except ET.ParseError:
    sys.exit(1)
wanted, under = int(os.environ.get("NTH") or 1), None
for n in nodes:
    m = re.findall(r"\d+", n.get("bounds", ""))
    if len(m) != 4:
        continue
    x1, y1, x2, y2 = map(int, m)
    text = n.get("text") or ""
    if mode == "below":
        hit = under is not None and bool(text) and y1 >= under
        if under is None and text == sys.argv[3]:
            under = y2
    else:
        hit = sys.argv[3] in text if mode == "containing" else mode in (text, n.get("content-desc"))
    wanted -= hit
    if hit and wanted == 0:
        print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
PY
}

# Taps what find_node finds; says so either way.
tap() {
  local at
  if at=$(find_node "$@"); then
    adb shell input tap $at
    echo "Tapped: $*"
    return 0
  fi
  echo "::warning title=Screenshots::Couldn't find \"$*\" on screen; skipped that step."
  return 1
}

# Presses and holds what find_node finds.
hold() {
  local at
  if at=$(find_node "$@"); then
    adb shell input swipe $at $at 1000
    echo "Held: $*"
    sleep 2
    return 0
  fi
  echo "::warning title=Screenshots::Couldn't find \"$*\" to hold; skipped that step."
  return 1
}

back() {
  adb shell input keyevent KEYCODE_BACK
  sleep 2
}

# Saves the screen as the next numbered picture, named after what it shows.
shot() {
  N=$((N + 1))
  local file
  file=$(printf '%s/%02d-%s.png' "$OUT" "$N" "$1")
  adb exec-out screencap -p > "$file"
  echo "Saved $(basename "$file")"
}

# A tidy status bar, as in store pictures: full battery and signal, no notification icons. The
# clock is left real, so it agrees with any time the app shows.
demo_mode() {
  adb shell settings put global sysui_demo_allowed 1
  adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e mobile hide > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e fully true > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null
}
PKG=app.music.pluck

adb install "$APK" || { echo "::error::Couldn't install the APK."; exit 1; }
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
demo_mode
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
sleep 15
# A fresh install has nothing on Home, so that's taken once a few artists have been played.
tap Explore && sleep 8 && shot explore

# Plays and likes an artist's first song, then moves on through its radio, which fills Home and the
# automatic playlists. YouTube may refuse the sound to GitHub's machines; the songs still count.
listen() { # search words, artist
  tap "Search YouTube Music" || return 1
  sleep 3
  adb shell input text "$1"
  adb shell input keyevent KEYCODE_ENTER
  sleep 10
  # Rows read "Artist · 3:45".
  if tap "More options"; then
    sleep 2
    tap Like
    sleep 5
  fi
  if tap containing " · "; then
    sleep 6
    if [ "${3:-}" = shoot ]; then
      shot search
      adb shell input tap 500 2150  # The mini player.
      sleep 3
      shot now-playing
      back
    fi
    for _ in 1 2 3; do tap Next && sleep 4; done
  fi
  back
}
listen "daft%spunk" "Daft Punk" shoot
listen "tame%simpala" "Tame Impala"
listen "khruangbin" "Khruangbin"

if tap Home; then
  sleep 25
  shot home
  # Clear of the mini player, which would take the press instead.
  adb shell input swipe 540 1600 540 800 800
  sleep 2
  if hold below "Songs you might like"; then
    shot song-menu
    back
  fi
fi
if tap Library; then
  sleep 4
  shot library
  if tap "Most played this month"; then
    sleep 3
    shot automatic-playlist
    back
  fi
fi
if tap Settings; then
  sleep 3
  shot settings
  back
fi

adb shell cmd uimode night yes
sleep 4
tap Home && sleep 6 && shot home-dark
adb shell cmd uimode night no

ls -la "$OUT"/*.png
