#!/usr/bin/env bash
# Banc de mesure avant (3.4.2) / après sur émulateur Android TV 9, 2 Go : ce n'est PAS une Mi Box.
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r'), $(adb shell cat /proc/meminfo | head -1 | tr -d '\r'), cœurs : $(adb shell nproc | tr -d '\r'), tas : $(adb shell getprop dalvik.vm.heapgrowthlimit | tr -d '\r')"
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb logcat -G 16M || true
adb shell mkdir -p /data/local/tmp/real
adb push out/real/mire.mp4 /data/local/tmp/real/ >/dev/null && adb shell chmod -R 755 /data/local/tmp/real
run() { timeout 1500 adb shell am instrument -w -e class "ma.laplateforme.benditv.PerfTest#$1" "$RUNNER" | tr -d '\r' | grep -v "^INSTRUMENTATION_STATUS" | grep -v "^\s*at androidx\|^\s*at java\|^\s*at org.junit\|^\s*at android\|^\s*at kotlin" | head -30; }
for v in avant apres; do
  echo "================ $v"
  adb uninstall $APP >/dev/null 2>&1; adb uninstall $APP.upgradetest >/dev/null 2>&1
  adb install out/$v.apk >/dev/null && adb install out/$v-test.apk >/dev/null && echo "$v installée"
  adb logcat -c
  run importer
  # Démarrage à froid (processus arrêté), catalogue complet en cache.
  for i in 1 2 3 4 5 6; do
    adb shell am force-stop $APP; sleep 3
    t=$(adb shell am start -W -n $APP/.ui.home.HomeActivity | tr -d '\r' | awk -F': ' '/TotalTime/{print $2}')
    echo "BENDITV PERF DEMARRAGE $v | émulateur | démarrage à froid $i, premier écran : $t ms"; sleep 8
  done
  adb shell am force-stop $APP; sleep 2
  run navigation
  adb shell am force-stop $APP; sleep 2
  run pendantActualisation
  adb shell am force-stop $APP; sleep 2
  run lecturePendantActualisation
  adb logcat -d -s System.out:I | grep "BENDITV PERF" | sed 's/^.*BENDITV PERF/BENDITV PERF/'
  echo "---- erreurs $v"
  adb logcat -d | grep -E "FATAL EXCEPTION|ANR in|OutOfMemory|SQLiteException" | head -20
  adb shell dumpsys meminfo $APP | grep -E "TOTAL|Java Heap|Native Heap" | head -5 | tr -d '\r'
  adb shell du -sh /data/data/$APP 2>/dev/null | tr -d '\r' || true
done
