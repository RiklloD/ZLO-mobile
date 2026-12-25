#!/bin/bash
# Records which code the app runs on its first screens, so that Android compiles it ahead of time
# (app/src/release/generated/baselineProfiles). An APK installed from GitHub has no store to do that.
#
# Needs a paired emulator with root (`adb root`). Run it when the first screens change much:
#   ./gradlew -Pprofile :app:assembleRelease && scripts/profile.sh emulator-5554
set -eu
cd "$(dirname "$0")/.."
a="adb -s ${1:?which device?}"; p=com.zlo.mobile; out=app/src/release/generated/baselineProfiles
$a root >/dev/null; $a wait-for-device
# Root restarts adb, and with it goes the way to a backend on this computer.
[ -z "${REVERSE:-}" ] || $a reverse "tcp:$REVERSE" "tcp:$REVERSE" >/dev/null
$a install -r app/build/outputs/apk/release/app-release.apk >/dev/null
$a shell cmd package compile -m verify -f $p >/dev/null
$a shell cmd package compile --reset $p >/dev/null
read -r w h <<< "$($a shell wm size | sed 's/.*: //; s/x/ /' | tr -d '\r')"
tap() { $a shell input tap $((w * $1 / 100)) $((h * $2 / 100)); sleep "${3:-1}"; }
flick() { $a shell "input swipe $((w / 2)) $((h * $1 / 100)) $((w / 2)) $((h * $2 / 100)) 120"; sleep .5; }
dump() {
    $a shell "kill -10 \$(pidof $p); sleep 1; cmd package dump-profiles --dump-classes-and-methods $p" >/dev/null
    $a shell "pidof $p >/dev/null || echo gone >&2; cat /data/misc/profman/$p-primary.prof.txt" | tr -d '\r' | grep -E '^[HSP]*L' | sort -u
}
mkdir -p $out
$a shell am force-stop $p
$a shell am start -W -n $p/.MainActivity >/dev/null; sleep 3
dump > $out/startup-prof.txt
# The list, a conversation, the composer, the shelves and the tabs.
for i in 1 2 3; do flick 70 25; flick 30 80; done
tap 50 36 2; flick 40 80; flick 80 40; $a shell input keyevent 4; sleep 1
tap 94 85 1.5; $a shell input keyevent 111; sleep .5; tap 50 12 1
for x in 22 40 60 10; do tap $x 85; done
for x in 50 83 17; do tap $x 92; done
dump > $out/baseline-prof.txt
wc -l $out/*.txt
