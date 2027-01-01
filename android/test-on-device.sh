#!/bin/sh
# Installs the debug build on the connected device and runs the tests; screenshots and log go to android/test-results.
cd "$(dirname "$0")"
pkg=io.github.daryooshborzuei.sedanevis
mkdir -p test-results
adb install -r -t app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
# a slow emulator's "... isn't responding" windows would cover the app
adb shell settings put global hide_error_dialogs 1
sleep 20
adb shell am force-stop com.android.launcher3
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
adb shell input keyevent 3
sleep 5
adb logcat -c
timeout 600 adb shell am instrument -w $pkg.test/androidx.test.runner.AndroidJUnitRunner | tee test-results/tests.txt
adb logcat -d > test-results/logcat.txt
grep -E "SedaNevis|AndroidRuntime|FATAL" test-results/logcat.txt | tail -80
adb pull /sdcard/Android/data/$pkg/files/. test-results/screens
adb logcat -c
timeout 600 sh ./test-floating.sh
floating=$?
grep -q "^OK (" test-results/tests.txt && [ $floating = 0 ]
