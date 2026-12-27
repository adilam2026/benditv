#!/usr/bin/env bash
# TVPlayer One 4.0 sur émulateur (voir .github/workflows/tvp1.yml). Ce n'est pas un appareil physique.
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
PASS=0; FAIL=0
ok() { echo "RESULTAT OK : $*"; PASS=$((PASS+1)); }
ko() { echo "RESULTAT ECHEC : $*"; FAIL=$((FAIL+1)); }
t() {
  local out
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | grep -E "TVP1|BENDITV|OK \(|FAIL|Error|at ma\.|Assertion|expected" | head -60
  echo "$out" | grep -q "OK (1 test)"
}
vcode() { adb shell dumpsys package "$APP" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
resumed() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "mResumedActivity|topResumedActivity" || true; }

adb shell getprop ro.build.version.release
adb shell getprop ro.build.characteristics
adb shell wm size
adb shell settings put global window_animation_scale 1
mkdir -p out/shots
adb shell mkdir -p /data/local/tmp/shots

adb install out/v6.apk >/dev/null && ok "3.6.0 installée (versionCode $(vcode))" || ko "installation 3.6.0"
adb install out/test6.apk >/dev/null || ko "installation du test 3.6.0"
if t "UpgradeTest#seed"; then ok "3.6.0 : playlist, favori et reprise enregistrés"; else ko "seed 3.6.0"; fi

adb install -r out/v7.apk >/dev/null && [ "$(vcode)" = "17" ] && ok "4.0.0 installée par-dessus la 3.6.0 (versionCode 17, même identifiant)" || ko "mise à jour vers 4.0.0"
adb install -r out/test7.apk >/dev/null || ko "installation du test 4.0.0"
if t "UpgradeTest#verify"; then ok "après mise à jour : playlist, favori et reprise conservés"; else ko "données après mise à jour"; fi

adb logcat -c
adb shell am start -W -n "$APP/.ui.home.HomeActivity" | tr -d '\r' | grep -E "TotalTime|WaitTime" || true
sleep 6
R="$(resumed)"; echo "$R"
if echo "$R" | grep -q "ModeChoiceActivity"; then ok "première ouverture après mise à jour : choix des trois modes"; else ko "choix des modes non proposé après la mise à jour"; fi
adb shell screencap -p /data/local/tmp/shots/00-apres-mise-a-jour.png
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am force-stop "$APP"

for c in "ModeTest#choixPuisSimplifie" "ModeTest#changementVersAvance" "RessourcesTest#toutesLesRessourcesSeChargent"; do
  adb shell am force-stop "$APP"
  if t "$c"; then ok "$c"; else ko "$c"; fi
done

# Variante privée : identifiant distinct, s'installe à côté de la version Google Play sans la remplacer,
# puis reprend ses données (même clé de signature) : playlist, favori, reprise, identifiants chiffrés.
DIRECT=ma.laplateforme.tvplayerone
DRUNNER=ma.laplateforme.tvplayerone.upgradetest/androidx.test.runner.AndroidJUnitRunner
td() {
  local out
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.$1" "$DRUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | grep -E "TVP1|BENDITV|OK \(|FAIL|Error|at ma\.|Assertion|expected" | head -60
  echo "$out" | grep -q "OK (1 test)"
}
adb install out/direct.apk >/dev/null && ok "variante privée installée à côté ($DIRECT)" || ko "installation de la variante privée"
adb install out/testdirect.apk >/dev/null || ko "installation du test de la variante privée"
adb shell pm list packages | tr -d '\r' | grep -E "ma.laplateforme.(benditv|tvplayerone)$" || true
[ "$(vcode)" = "17" ] && ok "version Google Play intacte après l'installation de la variante privée" || ko "version Google Play modifiée"
adb shell am start -W -n "$DIRECT/ma.laplateforme.benditv.ui.home.HomeActivity" | tr -d '\r' | grep -E "TotalTime|Status" || true
sleep 5
adb shell screencap -p /data/local/tmp/shots/20-variante-privee-proposition-reprise.png
adb shell am force-stop "$DIRECT"
if td "TransferTest#stage"; then ok "variante privée : reprise des données préparée"; else ko "reprise des données (préparation)"; fi
adb shell am force-stop "$DIRECT"
if td "UpgradeTest#verifyTransferred"; then ok "variante privée : playlist, favori, reprise et identifiants chiffrés repris"; else ko "données reprises dans la variante privée"; fi
adb logcat -d | tr -d '\r' | grep -E "BendiTransfer" | head -10 || true

adb logcat -d -t 400 | tr -d '\r' | grep -E "FATAL|AndroidRuntime" | head -20 || true
adb pull /data/local/tmp/shots out/shots >/dev/null 2>&1 || true
echo "BILAN : $PASS réussis, $FAIL échoués"
[ "$FAIL" -eq 0 ]
