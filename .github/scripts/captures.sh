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

# --- Écran Direct TV : répartition des colonnes en 720p, 1080p et 4K (retour de recette Mi Box du 27/12) ---
if adb shell pm list features | grep -q leanback; then
  echo "== Colonnes de l'écran Direct =="
  for cfg in "720p 1280x720 213" "1080p 1920x1080 320" "4k 3840x2160 640" "1080p-densite-240 1920x1080 240" "4k-densite-320 3840x2160 320"; do
    set -- $cfg
    adb shell wm size "$2"; adb shell wm density "$3"; sleep 5
    echo "Taille demandée $2 à $3 ppp, taille obtenue : $(adb shell wm size | tr -d '\r' | tr '\n' ' ')"
    adb shell am force-stop $APP
    adb logcat -c
    out="$(adb shell am instrument -w -e tag "$1" -e class "ma.laplateforme.benditv.CaptureTest#colonnes" "$RUNNER" | tr -d '\r')"
    echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | grep -E "OK \(|FAIL|Error|assert|:" | head -12
    echo "$out" | grep -q "OK (1 test)" && echo "ETAPE OK : colonnes $1" || echo "ETAPE ECHEC : colonnes $1"
    adb logcat -d -s System.out:I | grep "BENDITV COLONNES" | sed 's/^.*BENDITV/BENDITV/' | tee -a out/journal.txt || true
  done
  adb shell wm size reset; adb shell wm density reset; sleep 4
  adb pull /data/local/tmp/shots out/shots >/dev/null
fi

# --- Nouveau logo Bendi (3.4.2) : démarrage, accueil, lanceur du système, portail web du QR ---
echo "== Logo Bendi =="
S=/data/local/tmp/shots
adb shell am force-stop $APP
adb shell "am start -n $APP/.ui.home.HomeActivity >/dev/null; for i in 1 2 3 4 5 6; do screencap -p $S/logo-demarrage-\$i.png; done"
sleep 7; adb shell screencap -p $S/logo-accueil.png
adb shell input keyevent KEYCODE_HOME; sleep 5; adb shell screencap -p $S/logo-lanceur.png
if adb shell pm list features | grep -q leanback; then
  # Grille « Applications » du lanceur Android TV, où se trouve la bannière de BendiTV.
  adb shell am start -n com.google.android.tvlauncher/.appsview.AppsViewActivity >/dev/null 2>&1 \
    || adb shell am start -a android.intent.action.ALL_APPS >/dev/null 2>&1 || true
  sleep 4; adb shell screencap -p $S/logo-lanceur-applis.png
  echo "lanceur Android TV capturé"
else
  adb shell input swipe 540 1900 540 500 400; sleep 3; adb shell screencap -p $S/logo-lanceur-applis.png
fi
adb shell am start -n $APP/.ui.pairing.PairingActivity >/dev/null; sleep 5
adb shell screencap -p $S/logo-ecran-qr.png
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 || true
U="$(adb shell cat /sdcard/u.xml | tr -d '\r' | grep -o 'http://[0-9.]*:[0-9]*/[0-9a-f]*' | head -1)"
if [ -n "$U" ]; then
  PORT="$(echo "$U" | sed 's#http://[0-9.]*:\([0-9]*\)/.*#\1#')"; PTH="${U#http://*/}"
  adb forward tcp:18080 tcp:$PORT >/dev/null
  curl -s -m 10 "http://127.0.0.1:18080/$PTH" > out/portail.html || true
  echo "portail : $(wc -c < out/portail.html) octets, logo intégré : $(grep -c 'data:image/png;base64' out/portail.html)"
  CH="$(command -v google-chrome || command -v chromium || command -v chromium-browser || true)"
  if [ -n "$CH" ]; then
    "$CH" --headless=new --no-sandbox --disable-gpu --hide-scrollbars --force-device-scale-factor=2.625 --window-size=412,915 \
      --screenshot="$PWD/out/logo-portail-web.png" "file://$PWD/out/portail.html" >/dev/null 2>&1 || true
  fi
  rm -f out/portail.html
else
  echo "adresse du portail introuvable à l'écran"
fi
adb shell am force-stop $APP
adb pull /data/local/tmp/shots out/shots >/dev/null
D=out/shots; [ -d out/shots/shots ] && D=out/shots/shots
[ -f out/logo-portail-web.png ] && cp out/logo-portail-web.png "$D/"
ls "$D" | grep logo || true
