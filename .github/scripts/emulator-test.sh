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
adb install out/v200.apk >/dev/null || ko "installation de la 2.0.0"
ok "2.0.0 installée ($OLD, versionCode $(vcode $OLD))"
adb install out/v4.apk >/dev/null || ko "installation de la 2.1.0 à côté de la 2.0.0"
ok "2.1.0 installée ($APP, versionCode $(vcode $APP))"

adb install out/test4.apk >/dev/null || ko "installation du test 2.1.0"
run_test seed
ok "2.1.0 : playlist de test, favori et position de reprise enregistrés"

adb install -r out/v5.apk >/dev/null || ko "mise à jour vers la 2.1.1"
[ "$(vcode $APP)" = "5" ] || ko "versionCode après mise à jour"
ok "2.1.1 installée par-dessus la 2.1.0 (versionCode 5)"
adb install -r out/test5.apk >/dev/null || ko "installation du test 2.1.1"
run_test verify
ok "après mise à jour : playlist, favori et position de reprise conservés"

adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
sleep 6
adb shell pidof "$APP" >/dev/null || ko "la 2.1.1 ne démarre pas"
ok "2.1.1 démarre"
adb shell am force-stop "$APP"

run_test privateAfterUpdate
ok "accès privé activé, attente de 30 s après 5 PIN faux"
adb shell am force-stop "$APP"
ok "appli arrêtée (redémarrage)"
run_test privateAfterRestart
ok "après redémarrage : toujours privée, attente conservée, lecture sans PIN, bon PIN accepté après l'attente"
adb shell pm list packages | grep -qx "package:$OLD" || ko "la 2.0.0 a disparu"
ok "2.0.0 toujours installée à côté"
