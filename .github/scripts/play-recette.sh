#!/usr/bin/env bash
# Recette Google Play de la 3.6.0 sur émulateur (voir .github/workflows/play-recette.yml) :
# 1) vraie mise à jour 3.5.0 (code 15) -> 3.6.0 (code 16) avec données conservées ;
# 2) captures de la fiche Store avec le catalogue de démonstration autorisé ;
# 3) Android 15+ : contenu hors des barres système, touche Retour ; 4) Mode Récepteur (TV).
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
FAIL=0
ok() { echo "RESULTAT OK : $*"; }
ko() { echo "RESULTAT ECHEC : $*"; FAIL=1; }
vcode() { adb shell dumpsys package "$1" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
run() { # classe#test
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | tail -40
  echo "$out" | grep -q "OK (1 test)" && { ok "$1"; return 0; } || { ko "$1"; return 1; }
}
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), écran $(adb shell wm size | tr -d '\r')"
if adb root >/dev/null 2>&1; then
  sleep 3; adb wait-for-device
  adb shell "setprop persist.sys.locale fr-FR; setprop ctl.restart zygote" || true
  sleep 10; adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
  sleep 8
fi
adb shell settings put system screen_off_timeout 1800000
# Message système « Affichage en plein écran » du premier lancement du lecteur : déjà confirmé, comme sur un appareil utilisé.
adb shell settings put secure immersive_mode_confirmations confirmed || true
adb shell svc power stayon true

echo "== 1. Mise à jour 3.5.0 -> 3.6.0 =="
adb install out/old.apk >/dev/null && ok "3.5.0 installée (code $(vcode $APP))" || ko "installation 3.5.0"
adb install out/test-old.apk >/dev/null || ko "installation du test 3.5.0"
run "UpgradeTest#seed"
adb install -r out/new.apk >/dev/null || ko "mise à jour vers la 3.6.0"
[ "$(vcode $APP)" = "16" ] && ok "3.6.0 installée par-dessus la 3.5.0 (code 16, même identifiant, même clé)" || ko "versionCode après mise à jour"
adb install -r out/test-new.apk >/dev/null || ko "installation du test 3.6.0"
run "UpgradeTest#verify"
adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
adb shell monkey -p "$APP" -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1 || true
sleep 8
adb shell pidof "$APP" >/dev/null && ok "la 3.6.0 démarre après la mise à jour" || ko "la 3.6.0 ne démarre pas"
adb shell am force-stop "$APP"
run "UpgradeTest#privateAfterUpdate"
adb shell am force-stop "$APP"
run "UpgradeTest#privateAfterRestart"

echo "== 2. Installation neuve et catalogue de démonstration =="
adb uninstall "$APP" >/dev/null 2>&1 || true
adb install out/new.apk >/dev/null && ok "3.6.0 installée (installation neuve)" || ko "installation neuve"
adb install -r out/test-new.apk >/dev/null || true
adb shell mkdir -p /data/local/tmp/store /data/local/tmp/shots
for f in out/store/*; do [ -f "$f" ] && adb push "$f" /data/local/tmp/store/ >/dev/null; done
adb shell chmod -R 755 /data/local/tmp/store; adb shell chmod 777 /data/local/tmp/shots
run "StoreCaptureTest#seed"
run "StoreCaptureTest#shots"
run "StoreCaptureTest#checks"
run "StoreCaptureTest#receiver"
adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/' > out/journal.txt || true
grep -E "BARRES|RETOUR|Récepteur|catalogue|visuel absent" out/journal.txt || true
adb logcat -d -b crash > out/crash.txt 2>/dev/null || true
if grep -q "$APP" out/crash.txt; then ko "plantage de l'appli dans le journal"; grep -A20 "$APP" out/crash.txt | head -60; else ok "aucun plantage de l'appli dans le journal"; fi
mkdir -p out/shots
adb pull /data/local/tmp/shots out/shots >/dev/null
ls -la out/shots/shots 2>/dev/null || ls -la out/shots
echo "RECETTE $([ $FAIL = 0 ] && echo "OK" || echo "AVEC ECHECS")"
exit 0
