#!/usr/bin/env bash
# Ajout de playlist par QR code sur émulateur Android TV (voir .github/workflows/qr.yml).
# Ce n'est PAS une Mi Box : émulateur Android TV (x86). Le téléphone est une WebView posée sur l'écran de la TV.
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
PASS=0; FAIL=0
ok() { echo "RESULTAT OK : $*"; PASS=$((PASS+1)); }
ko() { echo "RESULTAT ECHEC : $*"; FAIL=$((FAIL+1)); }
t() {
  local out
  adb logcat -c
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.PairingTest#$1" "$RUNNER" | tr -d '\r')"
  adb logcat -d | grep -o "BENDITV-QR.*" | head -30
  if echo "$out" | grep -q "OK (1 test)"; then return 0; fi
  echo "$out" | grep -v "^\s*at " | head -25
  echo "--- journal système (échec $1) ---"
  adb logcat -d -v time | grep -E "AndroidRuntime|FATAL|ANR in|Application Not Responding|BendiTV|benditv|Choreographer|System.err|StrictMode|OutOfMemory" | grep -v "BENDITV-QR" | tail -80
  adb shell dumpsys activity processes 2>/dev/null | grep -A2 "ma.laplateforme.benditv" | head -10
  return 1
}
API="$(adb shell getprop ro.build.version.release | tr -d '\r')"
echo "Android $API ($(adb shell getprop ro.build.characteristics | tr -d '\r'))"
if adb root >/dev/null 2>&1; then
  sleep 3; adb wait-for-device
  adb shell "setprop persist.sys.locale fr-FR; setprop ctl.restart zygote" || true
  sleep 10; adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
  sleep 8
fi
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell mkdir -p /data/local/tmp/shots; adb shell chmod 777 /data/local/tmp/shots
adb shell pm list packages | grep -i webview || echo "INFO : aucun paquet WebView listé"

adb install out/cur.apk >/dev/null && ok "version testée installée" || ko "installation"
adb install out/test-cur.apk >/dev/null || ko "installation des tests"

t xtreamFilmsLents && ok "Xtream (3 000 chaînes, films qui répondent en 35 s) : « Playlist ajoutée » sur le téléphone dès que le direct est prêt, films et séries chargés ensuite sur la TV" || ko "Xtream avec films lents"
t accesRefusepuisCorrige && ok "mot de passe refusé : erreur « Accès refusé » sur la TV et le téléphone, rien n'est gardé ; « Corriger et renvoyer » puis succès" || ko "accès refusé puis correction"
t lienIntrouvable && ok "lien M3U introuvable (404) : erreur claire des deux côtés, rien n'est gardé" || ko "lien introuvable"
t serveurMuet && ok "serveur qui ne répond plus : arrêt avec « ne répond plus » après le délai (20 s en test, 90 s dans l'appli), playlist supprimée" || ko "serveur muet"
t grosM3u && ok "gros catalogue M3U (40 000 lignes) : avancement visible sur le téléphone, puis succès" || ko "gros catalogue"
t tvInjoignable && ok "TV injoignable pendant le chargement : le téléphone affiche « La TV ne répond plus »" || ko "TV injoignable"

rm -rf out/shots; adb pull /data/local/tmp/shots out/shots >/dev/null 2>&1 || true
echo "BILAN QR Android $API : $PASS vérifications réussies, $FAIL en échec"
exit 0
