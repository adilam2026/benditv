#!/usr/bin/env bash
# Catégories smartphone (4.2.0) et navigation Films / Séries TV sur émulateur (voir .github/workflows/vodnav.yml).
# Ce n'est pas une Mi Box ni un téléviseur réel : mesures comparatives seulement.
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
PASS=0; FAIL=0
ok() { echo "RESULTAT OK : $*"; PASS=$((PASS+1)); }
ko() { echo "RESULTAT ECHEC : $*"; FAIL=$((FAIL+1)); }
t() {
  local out
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | grep -E "TVP-VODNAV|TVP-CAT|TVP1|BENDITV|OK \(|FAIL|Error|at ma\.|Assertion|expected" | head -80
  echo "$out" | grep -q "OK (1 test)"
}
vcode() { adb shell dumpsys package "$APP" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }

adb shell getprop ro.build.version.release
adb shell getprop ro.build.characteristics
adb shell wm size; adb shell wm density
adb shell settings put global window_animation_scale 1
mkdir -p out/shots
adb shell mkdir -p /data/local/tmp/shots

# Mise à jour 4.1.0 -> 4.2.0 : playlist, favori et reprise conservés (même identifiant, installation par-dessus).
adb install out/old.apk >/dev/null && ok "4.1.0 installée (versionCode $(vcode))" || ko "installation 4.1.0"
adb install out/testold.apk >/dev/null || ko "installation du test 4.1.0"
if t "UpgradeTest#seed"; then ok "4.1.0 : playlist, favori et reprise enregistrés"; else ko "seed 4.1.0"; fi
adb install -r out/new.apk >/dev/null && [ "$(vcode)" = "23" ] && ok "4.2.0 installée par-dessus la 4.1.0 (versionCode 23)" || ko "mise à jour vers 4.2.0"
adb install -r out/testnew.apk >/dev/null || ko "installation du test 4.2.0"
if t "UpgradeTest#verify"; then ok "après mise à jour : playlist, favori et reprise conservés"; else ko "données après mise à jour"; fi

for c in "ModeTest#choixPuisSimplifie" "ModeTest#changementVersAvance" "VodNavTest#avance" "VodNavTest#simplifie" \
  "PhoneCatTest#filmsAvance" "PhoneCatTest#paysageEtThemes" "PhoneCatTest#simplifie" "PhoneCatTest#direct"; do
  adb shell am force-stop "$APP"
  adb logcat -c
  if t "$c"; then ok "$c"; else ko "$c"; fi
  adb logcat -d | tr -d '\r' | grep -E "TVP-PERF|TVP-VODNAV|TVP-CAT" | head -120 || true
done

adb shell dumpsys meminfo "$APP" | tr -d '\r' | grep -E "TOTAL PSS|TOTAL:|Java Heap|Native Heap" | head -5 || true
adb logcat -d -t 600 | tr -d '\r' | grep -E "FATAL|AndroidRuntime" | head -20 || true
adb pull /data/local/tmp/shots out/shots >/dev/null 2>&1 || true
echo "BILAN : $PASS réussis, $FAIL échoués"
[ "$FAIL" -eq 0 ]
