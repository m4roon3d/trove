#!/usr/bin/env bash
# Fresh install on a clean emulator, open trove, poke around, and keep any crash.
set -u
PKG=com.keepsakeai.app.debug
OUT=smoke-out
mkdir -p "$OUT"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk > "$OUT/install.txt" 2>&1 || adb install -r app/build/outputs/apk/debug/app-debug.apk >> "$OUT/install.txt" 2>&1
adb logcat -c
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 20
adb exec-out screencap -p > "$OUT/after-launch.png"
# A few hundred random taps and swipes, slowly, staying inside trove.
adb shell monkey -p "$PKG" --pct-syskeys 0 --pct-appswitch 0 --throttle 250 -s 42 -v 400 > "$OUT/monkey.txt" 2>&1 || true
sleep 5
adb exec-out screencap -p > "$OUT/after-monkey.png"
adb shell dumpsys meminfo "$PKG" > "$OUT/meminfo.txt" 2>&1 || true
adb shell am memory-limiter status > "$OUT/memory-limiter.txt" 2>&1 || true
adb shell dumpsys activity exit-info "$PKG" > "$OUT/exit-info.txt" 2>&1 || true
adb logcat -d -v threadtime > "$OUT/logcat.txt"
adb logcat -d -b crash > "$OUT/crash-buffer.txt" 2>/dev/null || true
grep -n -A60 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/fatal.txt" || true
grep -n -B2 -A30 "ANR in $PKG" "$OUT/logcat.txt" >> "$OUT/fatal.txt" || true
echo "Memory after the run:"; grep -E "TOTAL PSS|TOTAL RSS|Java Heap|Native Heap|Graphics" "$OUT/meminfo.txt" | head -8 || true
grep -n -i "MemoryLimiter\|lowmemorykiller.*$PKG\|Killing.*$PKG" "$OUT/logcat.txt" | head -10 >> "$OUT/fatal.txt" || true
# Did trove even install and start?
if ! grep -q "Success" "$OUT/install.txt"; then echo "INSTALL FAILED"; cat "$OUT/install.txt"; exit 1; fi
if [ -s "$OUT/fatal.txt" ]; then
  echo "CRASH FOUND"; head -80 "$OUT/fatal.txt"
  exit 1
fi
echo "No crash in launch + 400 monkey events"
exit 0
