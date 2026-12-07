#!/usr/bin/env bash
# Plays music on the emulator for a while, the way a listener would, to catch songs that stop
# playing after a few have gone by: a search, a song with radio after it, a few minutes of songs
# ending by themselves, then skipping to the next song every 45 seconds. Every minute it notes
# whether music is playing. At the end it prints Pluck's player log (lookups, refused audio
# requests, playback errors) and a summary. Run by playback-soak.yml.
#
# Usage: playback-soak.sh APK PACKAGE MINUTES_PLAYING MINUTES_SKIPPING
set -u
APK=$1
PKG=$2
PLAY_MIN=${3:-6}
SKIP_MIN=${4:-10}
OUT=${RUNNER_TEMP:-/tmp}
DUMP=/sdcard/ui.xml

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
for n in nodes:
    m = re.findall(r"\d+", n.get("bounds", ""))
    if len(m) != 4:
        continue
    x1, y1, x2, y2 = map(int, m)
    text = n.get("text") or ""
    if (mode == "containing" and sys.argv[3] in text) or mode in (text, n.get("content-desc")):
        print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
PY
}

tap() {
  local at
  at=$(find_node "$@") || { echo "Couldn't find \"$*\" on screen."; return 1; }
  adb shell input tap $at
}

# "playing", "paused", "buffering", "error" or "none", from Android's media sessions.
state() {
  local line
  line=$(adb shell dumpsys media_session | grep -m1 -A20 "package=$PKG" | grep -m1 -o "state=PlaybackState {state=[A-Z_]*" )
  case "$line" in
    *PLAYING*) echo playing ;;
    *PAUSED*) echo paused ;;
    *BUFFERING*) echo buffering ;;
    *ERROR*) echo error ;;
    *STOPPED*|*NONE*) echo stopped ;;
    *) echo "none(${line:-no session})" ;;
  esac
}

adb install "$APK" || { echo "::error::Couldn't install the APK."; exit 1; }
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am start -W -n "$PKG/app.music.pluck.MainActivity"
sleep 12
tap "Search YouTube Music" || exit 1
sleep 3
adb shell input text "daft%spunk"
adb shell input keyevent KEYCODE_ENTER
sleep 10
tap containing " · " || { echo "::error::No search results; YouTube may have refused this machine."; exit 1; }
sleep 10

playing=0; total=0
note() {
  local s; s=$(state)
  total=$((total + 1)); [ "$s" = playing ] && playing=$((playing + 1))
  echo "$(date +%H:%M:%S) $1: $s"
  echo "$s" >> "$OUT/states.txt"
}

echo "Letting songs play by themselves for $PLAY_MIN minutes."
for _ in $(seq "$PLAY_MIN"); do sleep 60; note "playing"; done

echo "Skipping to the next song every 45 seconds for $SKIP_MIN minutes."
end=$(( $(date +%s) + SKIP_MIN * 60 ))
while [ "$(date +%s)" -lt "$end" ]; do
  adb shell cmd media_session dispatch next > /dev/null 2>&1
  sleep 45
  note "after skip"
done

adb logcat -d > "$OUT/logcat.txt"
grep -E "PluckPlayer|ExoPlayerImplInternal|AndroidRuntime|FATAL" "$OUT/logcat.txt" > "$OUT/player-log.txt"
echo "----- Player log -----"
cat "$OUT/player-log.txt" | cut -c1-400 | tail -300
echo "----- Summary -----"
errors=$(grep -c "Playback error" "$OUT/player-log.txt")
refused=$(grep -c "Audio request answered" "$OUT/player-log.txt")
echo "Playing at $playing of $total checks. Playback errors: $errors. Refused audio requests: $refused."
echo "::notice title=Playback soak::Playing at $playing of $total checks; $errors playback errors; $refused refused audio requests."
exit 0
