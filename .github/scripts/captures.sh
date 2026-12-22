#!/usr/bin/env bash
# Captures réelles de la 2.1 sur émulateur (voir .github/workflows/captures.yml).
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
run() {
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.CaptureTest#$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | head -80
  echo "$out" | grep -q "OK (1 test)" && echo "ETAPE OK : $1" || echo "ETAPE ECHEC : $1"
}
adb shell wm size
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb install out/v3.apk >/dev/null && echo "2.1 installée"
adb install out/test.apk >/dev/null && echo "test installé"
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
