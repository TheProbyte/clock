#!/usr/bin/env bash
# Opens each screen of a debug build over made-up alarms and timers on an emulator and saves a screenshot.
# Usage: screens.sh <debug.apk> <out dir>
set -u
A="$ANDROID_HOME/platform-tools/adb"
P=com.theprobyte.clock
APK="$1"; OUT="$2"
mkdir -p "$OUT"
"$A" install -r "$APK"
"$A" shell pm grant $P android.permission.POST_NOTIFICATIONS || true
"$A" shell appops set $P USE_FULL_SCREEN_INTENT allow || true
for k in window_animation_scale transition_animation_scale animator_duration_scale; do "$A" shell settings put global "$k" 0; done
"$A" shell svc power stayon true
"$A" shell settings put system screen_off_timeout 2147483647
"$A" shell settings put secure lockscreen.disabled 1 || true
"$A" shell locksettings set-disabled true || true
wake() {
  "$A" shell input keyevent KEYCODE_WAKEUP || true
  "$A" shell wm dismiss-keyguard || true
  "$A" shell input keyevent 82 || true
}
wake
"$A" logcat -c
# The log as it happens (kept even if the emulator dies part way).
"$A" logcat -v time > "$OUT/live.txt" 2>&1 &

# The emulator gone (it sometimes dies): say where, and stop rather than wait for it forever.
alive() {
  if [ "$(timeout 15 "$A" get-state 2>/dev/null)" != "device" ]; then
    echo "::error::The emulator stopped answering before $1."
    tail -60 "$OUT/live.txt"
    exit 1
  fi
}

snap() { timeout 30 "$A" exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }

shot() {
  alive "$1"
  wake
  "$A" shell am start -n $P/.MainActivity --es shot "$1" > /dev/null
  sleep "${2:-4}"
  snap "$1"
}

# What went wrong, if anything did, and how smooth the frames were.
crashes() {
  "$A" logcat -d -b crash > "$OUT/crashes.txt" || true
  "$A" logcat -d | grep -E "AndroidRuntime|FATAL|$P|Chime" | tail -300 > "$OUT/log.txt" || true
  "$A" shell run-as $P cat files/crash.txt >> "$OUT/crashes.txt" 2>/dev/null || true
  "$A" shell run-as $P cat /data/user_de/0/$P/files/crash.txt >> "$OUT/crashes.txt" 2>/dev/null || true
  "$A" shell dumpsys gfxinfo $P > "$OUT/frames.txt" 2>/dev/null || true
  cat "$OUT/crashes.txt"
  grep -E "Total frames rendered|Janky frames|percentile" "$OUT/frames.txt" | head -8
}
start() { wake; "$A" shell am start -n $P/.MainActivity --es shot "$1" > /dev/null; sleep "${2:-3}"; }

# The ringing screen over the lock screen, as an alarm brings it (a debug hook rings a made-up alarm).
ring_shot() {
  start "$1" 3
  "$A" shell input keyevent KEYCODE_SLEEP || true
  sleep 2
  "$A" shell am broadcast -n $P/.DebugRing --es what "$1" > /dev/null || true
  sleep 5
  snap "$1"
  "$A" shell am broadcast -n $P/.DebugRing --es what stop > /dev/null || true
  sleep 1
  wake
}

# The shade pulled down over the notifications Chime leaves (the 2-hour notice, a timer running, the stopwatch).
shade_shot() {
  start shade 5
  "$A" shell cmd statusbar expand-notifications || true
  sleep 3
  snap shade
  "$A" shell cmd statusbar collapse || true
}

# A page pulled down with a real swipe (everything lower, nearer the thumb).
low_shot() {
  start "$1" 4
  "$A" shell input swipe 540 520 540 1500 450
  sleep 2
  snap "${1}_low"
}

# The first open names a shot too: the hooks switch to the plain fade, and the emulator's software graphics
# die on the eased one (it did, three runs in a row, on a plain first open).
"$A" shell am start -n $P/.MainActivity --es shot home > /dev/null
sleep 6

# Only the screens asked for (SHOTS="home ring"), each given the longest wait any needs.
if [ -n "${SHOTS:-}" ]; then
  for s in $SHOTS; do
    case "$s" in
      ring_alarm|ring_timer) ring_shot "$s" ;;
      shade) shade_shot ;;
      *_low) low_shot "${s%_low}" ;;
      *) shot "$s" 6 ;;
    esac
  done
  crashes
  exit 0
fi
for s in first home home_empty menu band_held weather weather_held weather_pull editor editor_new sounds spotify timers timer_set timer_drag timer_lift timer_held timers_empty timer_new stopwatch swipe_mid swipe_land stopwatch_held stopwatch_zero world city_held world_empty cities your_city settings settings_ringing settings_time settings_sure settings_look settings_feel settings_updates settings_help settings_search; do
  shot "$s"
done
ring_shot ring_alarm
shade_shot
ring_shot ring_timer
for s in ${EXTRA_SHOTS:-}; do shot "$s"; done
crashes
