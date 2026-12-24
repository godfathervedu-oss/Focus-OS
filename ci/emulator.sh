#!/bin/bash
# Smoke test on a real Android runtime. Each instrumentation call is a fresh app process.
set -u
mkdir -p ci-out/shots
OUT=ci-out/emulator.log; : > $OUT
fail=0
adb install -r app/build/outputs/apk/debug/app-debug.apk >>$OUT 2>&1 || fail=1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >>$OUT 2>&1 || fail=1
adb logcat -c

run() {
  r=$(adb shell am instrument -w -e class "dev.focusos.SmokeTest#$1" dev.focusos.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
  echo "== $1"; echo "$r"
  echo "$r" | grep -q "^OK (1 test)" || fail=1
}
{
  adb shell wm size 1080x2340; adb shell wm density 440
  run a_onboardingAndScreens
  adb shell am force-stop dev.focusos
  run b_persistsAcrossRestartAndLightTheme
  adb shell am force-stop dev.focusos
  adb shell wm size 640x1136; adb shell wm density 320      # 320 x 568 dp
  run c_smallScreen
  adb shell wm size reset; adb shell wm density reset
} >>$OUT 2>&1
adb exec-out run-as dev.focusos tar -c -C files shots | tar -x -C ci-out

# Does the blocker really close an unapproved app during study? (A session from test a_ is still running.)
{
  echo "== enforcement"
  adb shell appops set dev.focusos GET_USAGE_STATS allow
  adb shell pm grant dev.focusos android.permission.POST_NOTIFICATIONS
  adb shell am start -n dev.focusos/.MainActivity; sleep 4
  adb shell settings put secure enabled_accessibility_services dev.focusos/dev.focusos.service.FocusAccessibilityService
  adb shell settings put secure accessibility_enabled 1; sleep 6
  adb exec-out screencap -p > ci-out/shots/60_home_enforcing.png
  for pkg in com.google.android.apps.maps com.google.android.apps.photos com.google.android.deskclock com.android.camera2; do
    adb shell pm list packages | grep -qx "package:$pkg" || continue
    adb shell monkey -p $pkg -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 3
    adb exec-out screencap -p > ci-out/shots/61_blocked.png
    top=$(adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity")
    echo "opened $pkg -> foreground: $top"
    if echo "$top" | grep -q "$pkg"; then echo "BLOCK FAILED"; fail=1; else echo "BLOCK OK"; fi
    break
  done
} >>$OUT 2>&1

adb logcat -d | grep -E -A30 "FATAL EXCEPTION" | head -80 > ci-out/crashes.log
[ -s ci-out/crashes.log ] && fail=1
cat $OUT
exit $fail
