#!/usr/bin/env bash
# Runs inside the emulator job of companion-screens.yml.
set -x
mkdir -p out
T=com.keepsakeai.app.debug
M=com.keepsakeai.metermate.debug
R=com.keepsakeai.radar.debug
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "out/$1.png"; }
tap() { python3 .github/scripts/tap_text.py "$1"; }
seed() {  # seed PACKAGE FILE
  adb push "seed/$2" "/data/local/tmp/$2" && adb shell chmod 644 "/data/local/tmp/$2"
  # One string, so the device's shell (not ours) splits it and the inner quotes reach sh -c intact.
  adb shell "run-as $1 sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/$2 shared_prefs/$2 && ls -l shared_prefs'"
}

adb shell wm size 1080x2400; adb shell wm density 440
sleep 20; adb shell input keyevent KEYCODE_HOME; sleep 5
adb install -r app-debug.apk; adb install -r metermate-debug.apk; adb install -r radar-debug.apk
for p in $T $M; do adb shell pm grant $p android.permission.POST_NOTIFICATIONS || true; done
adb shell dumpsys package $M | grep -i "TROVE_LINK" > out/link-permission.txt || true

# trove once, so its folders exist; then its own expiry for Radar to find.
adb shell monkey -p $T -c android.intent.category.LAUNCHER 1; sleep 25; adb shell am force-stop $T
seed $T reminders.xml
seed $M meter.xml
seed $R radar.xml

# Meter Mate (swipes start well above the gesture bar, which would go Home)
adb shell monkey -p $M -c android.intent.category.LAUNCHER 1; shot meter-home 10
adb shell input swipe 540 1500 540 600 600; shot meter-readings
tap "Setup"; shot meter-setup 4
adb shell input keyevent KEYCODE_BACK; sleep 2

# Radar
adb shell monkey -p $R -c android.intent.category.LAUNCHER 1; shot radar-home 10
adb shell input swipe 540 1500 540 700 600; shot radar-home-2
tap "Samsung 55in TV"; shot radar-detail 4
adb shell input keyevent KEYCODE_BACK; sleep 2
tap "Add"; shot radar-add 4
adb shell input keyevent KEYCODE_BACK; sleep 2

# What trove received over the link, and how it shows it.
adb shell "run-as $T cat shared_prefs/reminders.xml" > out/trove-reminders.txt || true
adb shell am force-stop $T
adb shell monkey -p $T -c android.intent.category.LAUNCHER 1; shot trove-home 25
adb shell input swipe 540 1400 540 700 600; shot trove-home-2

# Switch trove to Onyx (dark): the companions should follow on their next open.
adb push seed/theme_prefs_onyx.xml /data/local/tmp/theme_prefs.xml && adb shell chmod 644 /data/local/tmp/theme_prefs.xml
adb shell am force-stop $T
adb shell "run-as $T sh -c 'cp /data/local/tmp/theme_prefs.xml shared_prefs/theme_prefs.xml'"
adb shell am force-stop $M; adb shell monkey -p $M -c android.intent.category.LAUNCHER 1; shot meter-onyx 10
adb shell am force-stop $R; adb shell monkey -p $R -c android.intent.category.LAUNCHER 1; shot radar-onyx 10

adb logcat -d > out/logcat.txt
grep -E "FATAL EXCEPTION" -A25 out/logcat.txt > out/crashes.txt || echo "none" > out/crashes.txt
# Empty files can't be uploaded as release assets.
find out -size 0 -print -delete
