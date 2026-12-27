#!/usr/bin/env bash
# Comparatif sur émulateur Android TV : même flux HLS (chaîne a : 360p, 720p, 1080p), même méthode pour chaque lecteur.
# - Lecteur déjà ouvert une fois (pas de premier lancement compté), puis ouverture du flux.
# - Première image : captures d'écran successives jusqu'à reconnaître la mire de test (barres de couleurs), heure de l'émulateur.
#   Précision d'environ ±0,5 s (durée d'une capture).
# - Processeur : application + services de décodage, moyenne de 15 relevés sur 30 s. Mémoire : PSS de l'application.
set -uo pipefail
HLS="$1"; URL=http://10.0.2.2:8090/a/master.m3u8
R=out/comparatif; mkdir -p $R; RES=$R/resultats.txt; : > $RES
( cd "$HLS" && exec python3 -m http.server 8090 >/dev/null 2>&1 ) &
SRV=$!
sleep 2
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
now() { adb shell date +%s%3N | tr -d '\r'; }

mire() { adb exec-out screencap -p > /tmp/f.png 2>/dev/null; python3 -c "
from PIL import Image
im=Image.open('/tmp/f.png').convert('RGB').resize((160,90)).convert('HSV')
b=[0]*6; n=0
for h,s,v in im.getdata():
    if s>120 and v>90: b[h*6//256]+=1
    n+=1
print(sum(1 for x in b if x>n*0.015))" 2>/dev/null || echo 0; }

first_frame() { # $1 = départ, heure de l'émulateur en ms
  for i in $(seq 1 90); do
    if [ "$(mire)" -ge 4 ]; then echo $(( $(now) - $1 )); return; fi
  done; echo -1
}

sample() { # $1 = paquet
  tot=0
  for i in $(seq 1 15); do
    pids=" $(adb shell pidof "$1" | tr -d '\r') "
    c=$(adb shell top -b -n 1 -q -o PID,%CPU,NAME | awk -v P="$pids" 'index(P," "$1" ") || $3 ~ /swcodec|media\.c2|codec|mediaserver/ {s+=$2} END {printf "%d", s}')
    tot=$((tot + ${c:-0})); sleep 2
  done
  echo $((tot / 15))
}
mem() { adb shell dumpsys meminfo "$1" | tr -d '\r' | awk '/TOTAL PSS:/ {print int($3/1024); exit} /^ *TOTAL / {print int($2/1024); exit}'; }
report() { echo "BENDITV COMPARATIF $1 premiere_image ${2} ms cpu_moyen ${3} % memoire_pss ${4} Mo" | tee -a $RES; }

# ---------------- TVPlayer One (moteur de lecture seul, écran de test)
APP=ma.laplateforme.benditv
adb install out/tvp1.apk >/dev/null && adb install out/tvp1-test.apk >/dev/null && echo "TVPlayer One installé"
adb shell am instrument -w -e tag chauffe -e class ma.laplateforme.benditv.LectureTest#premiere $APP.upgradetest/androidx.test.runner.AndroidJUnitRunner >/dev/null 2>&1
adb logcat -c
adb shell am instrument -w -e tag comparatif -e class ma.laplateforme.benditv.LectureTest#lecture40 $APP.upgradetest/androidx.test.runner.AndroidJUnitRunner >/tmp/tvp1.txt 2>&1 &
INS=$!
t0=""; for i in $(seq 1 60); do t0=$(adb logcat -d -s System.out:I | grep -o "COMPARATIF_DEPART [0-9]*" | awk '{print $2}' | tail -1); [ -n "$t0" ] && break; sleep 0.3; done
ff=$(first_frame "${t0:-0}"); sleep 4
adb exec-out screencap -p > $R/tvplayerone.png
cpu=$(sample "$APP"); m=$(mem "$APP")
wait $INS
report "TVPlayer_One" "$ff" "$cpu" "$m"
adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/' | tee -a $RES

open_url() { adb shell am start -a android.intent.action.VIEW -d "$URL" -t "video/*" "$@" >/dev/null 2>&1; }
leave() { adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input keyevent HOME; sleep 4; }

# ---------------- VLC
if [ -f out/vlc.apk ]; then
  adb install out/vlc.apk >/dev/null && echo "VLC installé" | tee -a $RES
  open_url -n org.videolan.vlc/.gui.video.VideoPlayerActivity; sleep 20
  adb exec-out screencap -p > $R/vlc-premier-lancement.png
  leave
  t0=$(now); open_url -n org.videolan.vlc/.gui.video.VideoPlayerActivity
  ff=$(first_frame "$t0"); sleep 4
  adb exec-out screencap -p > $R/vlc.png
  cpu=$(sample org.videolan.vlc); m=$(mem org.videolan.vlc)
  report "VLC" "$ff" "$cpu" "$m"
  adb shell am force-stop org.videolan.vlc
else echo "VLC non téléchargé" | tee -a $RES; fi

# ---------------- Kodi
if [ -f out/kodi.apk ]; then
  adb install -g out/kodi.apk >/dev/null && echo "Kodi installé" | tee -a $RES
  for p in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do adb shell pm grant org.xbmc.kodi android.permission.$p 2>/dev/null; done
  adb shell appops set org.xbmc.kodi MANAGE_EXTERNAL_STORAGE allow 2>/dev/null
  open_url -p org.xbmc.kodi; sleep 120
  adb exec-out screencap -p > $R/kodi-premier-lancement.png
  leave
  t0=$(now); open_url -p org.xbmc.kodi
  ff=$(first_frame "$t0"); sleep 4
  adb exec-out screencap -p > $R/kodi.png
  cpu=$(sample org.xbmc.kodi); m=$(mem org.xbmc.kodi)
  report "Kodi" "$ff" "$cpu" "$m"
fi
kill $SRV 2>/dev/null || true
exit 0
