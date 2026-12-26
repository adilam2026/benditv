#!/usr/bin/env bash
# Scénario de test sur émulateur (voir .github/workflows/emulator.yml).
set -euo pipefail
APP=ma.laplateforme.benditv
OLD=ma.laplateforme.benditv.test
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
ok() { echo "RESULTAT OK : $*"; }
ko() { echo "RESULTAT ECHEC : $*"; exit 1; }
vcode() { adb shell dumpsys package "$1" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
run_test() {
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.UpgradeTest#$1" "$RUNNER" | tr -d '\r')"
  echo "$out"
  echo "$out" | grep -q "OK (1 test)" || ko "test $1"
}

adb shell getprop ro.build.version.release
adb install out/v5.apk >/dev/null || ko "installation de la 3.4.2"
ok "3.4.2 installée ($APP, versionCode $(vcode $APP))"

adb install out/test5.apk >/dev/null || ko "installation du test 3.4.2"
run_test seed
ok "3.4.2 : playlist de test, favori et position de reprise enregistrés"

adb install -r out/v6.apk >/dev/null || ko "mise à jour vers la 3.5.0"
[ "$(vcode $APP)" = "15" ] || ko "versionCode après mise à jour"
ok "3.5.0 installée par-dessus la 3.4.2 (versionCode 15, même identifiant, même clé)"
adb install -r out/test6.apk >/dev/null || ko "installation du test 3.5.0"
run_test verify
ok "après mise à jour : playlist, favori et position de reprise conservés"

adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
sleep 8
adb shell pidof "$APP" >/dev/null || ko "la 3.5.0 ne démarre pas"
ok "3.5.0 démarre après la mise à jour"
adb shell am force-stop "$APP"

run_test privateAfterUpdate
ok "accès privé activé, attente de 30 s après 5 PIN faux"
adb shell am force-stop "$APP"
ok "appli arrêtée (redémarrage)"
run_test privateAfterRestart
ok "après redémarrage : toujours privée, attente conservée, lecture sans PIN, bon PIN accepté après l'attente"
