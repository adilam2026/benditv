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
adb install out/v3.apk >/dev/null || ko "installation de la 2.1 à côté de la 2.0.0"
adb shell pm list packages | grep -qx "package:$OLD" || ko "la 2.0.0 a disparu"
adb shell pm list packages | grep -qx "package:$APP" || ko "la 2.1 est absente"
ok "2.1 installée à côté de la 2.0.0 ($APP, versionCode $(vcode $APP))"

adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
sleep 6
adb shell pidof "$APP" >/dev/null || ko "la 2.1 ne démarre pas"
ok "2.1 démarre"
adb shell am force-stop "$APP"

adb install out/test.apk >/dev/null || ko "installation du test"
run_test seed
ok "playlist de test, favori et position de reprise enregistrés"

adb install -r out/v4.apk >/dev/null || ko "mise à jour de la 2.1"
[ "$(vcode $APP)" = "4" ] || ko "versionCode après mise à jour"
ok "mise à jour installée par-dessus (versionCode 4)"
run_test verify
ok "après mise à jour : playlist, favori et position de reprise conservés"

adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
sleep 6
adb shell pidof "$APP" >/dev/null || ko "la 2.1 mise à jour ne démarre pas"
adb shell pm list packages | grep -qx "package:$OLD" || ko "la 2.0.0 a disparu"
ok "2.1 mise à jour démarre, 2.0.0 toujours installée"
