#!/usr/bin/env bash
# Mesures avant/après sur émulateur Android TV (voir .github/workflows/mesures.yml).
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
for v in avant apres; do
  echo "================ $v"
  adb uninstall $APP >/dev/null 2>&1; adb uninstall $APP.upgradetest >/dev/null 2>&1
  adb install out/$v.apk >/dev/null && adb install out/$v-test.apk >/dev/null && echo "$v installée"
  adb logcat -c
  adb shell am instrument -w -e class "ma.laplateforme.benditv.MesuresTest#seed" "$RUNNER" | tr -d '\r' | grep -v "^INSTRUMENTATION_STATUS" | grep -v "^\s*at androidx\|^\s*at java\|^\s*at org.junit\|^\s*at android" | head -40
  # Démarrage à froid (processus arrêté) puis à chaud (application en arrière-plan), 6 fois chacun.
  for i in 1 2 3 4 5 6; do
    adb shell am force-stop $APP; sleep 2
    t=$(adb shell am start -W -n $APP/.ui.home.HomeActivity | tr -d '\r' | awk -F': ' '/TotalTime/{print $2}')
    echo "BENDITV DEMARRAGE $v froid $i : $t ms"; sleep 6
  done
  for i in 1 2 3 4 5 6; do
    adb shell input keyevent KEYCODE_HOME; sleep 3
    t=$(adb shell am start -W -n $APP/.ui.home.HomeActivity | tr -d '\r' | awk -F': ' '/TotalTime/{print $2}')
    echo "BENDITV DEMARRAGE $v chaud $i : $t ms"; sleep 4
  done
  adb shell am force-stop $APP; sleep 2
  adb shell am instrument -w -e class "ma.laplateforme.benditv.MesuresTest#mesures" "$RUNNER" | tr -d '\r' | grep -v "^INSTRUMENTATION_STATUS" | grep -v "^\s*at androidx\|^\s*at java\|^\s*at org.junit\|^\s*at android" | head -40
  adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/'
done
