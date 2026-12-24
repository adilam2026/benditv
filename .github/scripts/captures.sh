#!/usr/bin/env bash
# Captures réelles de la 3.0 sur émulateur (voir .github/workflows/captures.yml).
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
run() {
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.CaptureTest#$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | head -80
  echo "$out" | grep -q "OK (1 test)" && echo "ETAPE OK : $1" || echo "ETAPE ECHEC : $1"
}
adb shell wm size
# Émulateur en français (dates et textes du système comme sur l'appareil d'Adil).
if adb root >/dev/null 2>&1; then
  sleep 3; adb wait-for-device
  adb shell "setprop persist.sys.locale fr-FR; setprop ctl.restart zygote" || true
  sleep 10; adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
  sleep 8
fi
adb shell getprop persist.sys.locale
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb install out/v3.apk >/dev/null && echo "3.0 installée"
adb install out/test.apk >/dev/null && echo "test installé"
adb shell mkdir -p /data/local/tmp/real
for f in out/real/*; do [ -f "$f" ] && adb push "$f" /data/local/tmp/real/ >/dev/null; done
adb shell chmod -R 755 /data/local/tmp/real
adb shell ls -la /data/local/tmp/real
adb shell mkdir -p /data/local/tmp/shots
adb shell chmod 777 /data/local/tmp/shots
run empty
run seed
adb logcat -d -s System.out:I | grep BENDITV || true
run shots
adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/' > out/journal.txt || true
cat out/journal.txt
mkdir -p out/shots
adb pull /data/local/tmp/shots out/shots >/dev/null
ls -la out/shots/shots 2>/dev/null || ls -la out/shots
run recette34
adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/' > out/journal.txt || true
grep -E "3\.4|FOCUS" out/journal.txt || true
adb pull /data/local/tmp/shots out/shots >/dev/null
