#!/usr/bin/env bash
# Lecture avant/après sur émulateur Android TV (voir .github/workflows/lecture.yml).
set -uo pipefail
HLS="$1"
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
( cd "$HLS" && python3 -m http.server 8090 >/dev/null 2>&1 ) &
SRV=$!
sleep 2
curl -s -o /dev/null -w "serveur HLS : %{http_code}\n" http://127.0.0.1:8090/a/master.m3u8
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
for v in avant apres; do
  echo "================ $v"
  adb uninstall $APP >/dev/null 2>&1; adb uninstall $APP.upgradetest >/dev/null 2>&1
  adb install out/$v.apk >/dev/null && adb install out/$v-test.apk >/dev/null && echo "$v installée"
  for t in premiere seconde; do
    adb shell am force-stop $APP; sleep 2
    adb logcat -c
    adb shell am instrument -w -e tag "$v-$t" -e class "ma.laplateforme.benditv.LectureTest#$t" "$RUNNER" | tr -d '\r' | grep -v "^INSTRUMENTATION_STATUS" | grep -v "^\s*at androidx\|^\s*at java\|^\s*at org.junit\|^\s*at android" | head -30
    adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/'
  done
done
kill $SRV 2>/dev/null || true
