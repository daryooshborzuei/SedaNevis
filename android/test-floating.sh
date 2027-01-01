#!/bin/sh
# The floating button on the connected device, without any test framework around it (that would lift the limits Android
# puts on the microphone in the background): recorded sentences are dictated into another app with the phone's keyboard.
cd "$(dirname "$0")"
pkg=io.github.daryooshborzuei.sedanevis
out=test-results/screens; mkdir -p $out
bad=0; n=0
say() { echo "FLOAT $*"; }
shot() { adb exec-out screencap -p > "$out/$1.png"; }
log() { adb logcat -d -s SedaNevisTest:I SedaNevis:V; }
ask() { # sends the extras and sets x, y to the button's middle
  n=$((n + 1)); adb shell am broadcast -n $pkg/.TestReceiver --es n $n "$@" >/dev/null; sleep 1.5
  at=$(log | grep "BUTTON $n " | tail -1 | sed "s/.*BUTTON $n //" | tr -d '\r'); x=${at% *}; y=${at#* }
}
field() { log | grep "FIELD \[" | tail -1 | sed 's/.*FIELD //' | tr -d '\r'; }
check() { # name, condition result
  if [ "$2" = 0 ]; then say "ok    $1"; else say "WRONG $1: field $(field), button $at"; bad=1; shot "wrong-$(echo "$1" | tr ' ' '-')"; fi
}
has() { i=0; while [ $i -lt 25 ]; do case "$(field)" in *"$1"*) return 0 ;; esac; sleep 1; i=$((i + 1)); done; return 1; }
open() { adb shell am start -n $pkg.test/$pkg.FieldActivity "$@" >/dev/null; sleep 4; adb shell input tap 400 420; sleep 3; }

adb shell ime reset >/dev/null 2>&1
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell am force-stop $pkg
adb shell pm grant $pkg android.permission.RECORD_AUDIO
adb shell settings put secure enabled_accessibility_services $pkg/$pkg.FloatingService
adb shell settings put secure accessibility_enabled 1
sleep 5
adb logcat -c
say "keyboard: $(adb shell settings get secure default_input_method)"
open
ask --es theme dark --es ui fa --ez auto true --ez shown true --ez with_keyboard false
case "$at" in *off*|*hidden*|'') check "the button is there" 1 ;; *) check "the button is there" 0 ;; esac
shot f1-rest

ask --es wav fa_gyro_0; adb shell input tap $x $y; sleep 2.5; shot f2-listening
adb shell dumpsys audio | grep -iE "silenced|source client" | tail -4
has دانشگاه; check "Persian, finished by silence" $?
sleep 1; shot f3-written
ask --es wav en_lessac_0 --ez auto false; adb shell input tap $x $y; sleep 6; adb shell input tap $x $y
has "بروم. Hello"; check "English after a space, finished by a tap" $?
ask --es wav fa_gyro_3; adb shell input swipe $x $y $x $y 7000
has همکاران; check "held while speaking" $?
case "$(adb shell settings get secure default_input_method)" in *$pkg*) check "the phone's keyboard stays" 1 ;; *) check "the phone's keyboard stays" 0 ;; esac

ask; adb shell input swipe $x $y 300 600 900; ask
[ "$x" -lt 200 ] 2>/dev/null; check "dragged to the left" $?
ask --es theme light --es wav en_lessac_0 --ez auto true; adb shell input tap $x $y; sleep 3; shot f4-light-left
adb shell input tap $x $y; sleep 5

open --ez web true
ask --es wav fa_gyro_0; before=$(log | grep -c "FIELD \["); adb shell input tap $x $y; sleep 9
i=0; while [ $i -lt 15 ] && [ "$(log | grep -c "FIELD \[")" = "$before" ]; do sleep 1; i=$((i + 1)); done
has دانشگاه; check "a field of a web page" $?
shot f5-web

adb shell input keyevent 3; sleep 2
ask --es wav en_lessac_0 --es theme dark; adb shell input tap $x $y; sleep 9; shot f6-no-field
sleep 5
ask --ez with_keyboard true; case "$at" in *hidden*) check "hidden without a keyboard" 0 ;; *) check "hidden without a keyboard" 1 ;; esac
open; ask; case "$at" in *hidden*|*off*) check "back with the keyboard" 1 ;; *) check "back with the keyboard" 0 ;; esac
ask --ez with_keyboard false
size=$(adb shell wm size | tail -1 | sed 's/.*: //' | tr -d '\r'); w=${size%x*}; h=${size#*x}
density=$(adb shell wm density | tail -1 | sed 's/.*: //' | tr -d '\r')
adb shell input swipe $x $y $((w / 2)) $((h - 130 * density / 160)) 1200; ask
case "$at" in *hidden*) check "dropped on the cross" 0 ;; *) check "dropped on the cross" 1 ;; esac
adb shell am start -n $pkg/.MainActivity >/dev/null; sleep 4; shot f7-options-hidden
ask --ez shown true --es theme light; adb shell am start -n $pkg/.MainActivity >/dev/null; sleep 3; shot f7-options

adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 3
open; ask --es wav en_lessac_0 --es theme dark; shot f8-landscape
[ "$x" -lt "$h" ] && [ "$y" -lt "$w" ]; check "on the screen in landscape" $?
before=$(log | grep -c "FIELD \["); adb shell input tap $x $y; sleep 3; shot f8-landscape-listening; sleep 6
[ "$(log | grep -c "FIELD \[")" -gt "$before" ]; check "written in landscape" $?
adb shell settings put system user_rotation 0; sleep 2

adb shell input keyevent 223; sleep 2; ask
case "$at" in *hidden*) say "ok    gone with the screen off" ;; *) say "note: still there with the screen off ($at): no lock screen here?" ;; esac
adb shell input keyevent 224; sleep 1; adb shell input keyevent 82; sleep 2; ask; say "after unlocking: $at"
log | grep -E " W | E " | tail -20
adb logcat -d | grep -E "FATAL|AndroidRuntime: (java|Process)" | head -5
if log | grep -q "silenced"; then say "WRONG the microphone is silenced in the background"; bad=1; fi
[ $bad = 0 ] && say "ALL OK"
exit $bad
