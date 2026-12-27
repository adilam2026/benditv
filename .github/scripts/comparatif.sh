#!/usr/bin/env bash
# Comparatif sur émulateur : même flux (chaîne a, 360p/720p/1080p), mêmes mesures pour chaque lecteur.
# Première image : capture d'écran toutes les ~0,4 s jusqu'à une image non noire (précision ±0,5 s).
# CPU : somme de l'application et des services de décodage, relevée toutes les 2 s pendant 30 s.
set -uo pipefail
HLS="$1"; URL=http://10.0.2.2:8090/a/master.m3u8
mkdir -p out/comparatif
( cd "$HLS" && python3 -m http.server 8090 >/dev/null 2>&1 ) &
SRV=$!
sleep 2
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true

lum() { adb exec-out screencap -p > /tmp/f.png 2>/dev/null; python3 -c "
from PIL import Image, ImageStat
im=Image.open('/tmp/f.png').convert('L'); w,h=im.size
print(int(ImageStat.Stat(im.crop((w//4,h//4,3*w//4,3*h//4))).mean[0]))" 2>/dev/null || echo 0; }

first_frame() { # $1 = démarrage (ms epoch)
  for i in $(seq 1 75); do
    l=$(lum); if [ "${l:-0}" -gt 40 ]; then echo $(( $(date +%s%3N) - $1 )); return; fi
  done; echo -1
}

sample() { # $1 = nom du processus de l'application
  tot=0; n=0
  for i in $(seq 1 15); do
    c=$(adb shell top -b -n 1 -q -o %CPU,NAME | awk -v p="$1" '$2==p || $2 ~ /swcodec|media\.c2|mediaserver|codec2/ {s+=$1} END {printf "%d", s}')
    tot=$((tot + ${c:-0})); n=$((n+1)); sleep 2
  done
  echo $((tot / n))
}

mem() { adb shell dumpsys meminfo "$1" | tr -d '\r' | awk '/TOTAL PSS:/ {print int($3/1024); exit} /^ *TOTAL / {print int($2/1024); exit}'; }

report() { echo "BENDITV COMPARATIF $1 premiere_image ${2} ms cpu_moyen ${3} % memoire_pss ${4} Mo"; }

# ---------------- TVPlayer One
APP=ma.laplateforme.benditv
adb install out/tvp1.apk >/dev/null && adb install out/tvp1-test.apk >/dev/null && echo "TVPlayer One installé"
adb shell am instrument -w -e tag warmup -e class ma.laplateforme.benditv.LectureTest#premiere $APP.upgradetest/androidx.test.runner.AndroidJUnitRunner >/dev/null 2>&1
adb logcat -c
t0=$(date +%s%3N)
adb shell am instrument -w -e tag comparatif -e class ma.laplateforme.benditv.LectureTest#lecture40 $APP.upgradetest/androidx.test.runner.AndroidJUnitRunner >/tmp/tvp1.txt 2>&1 &
INS=$!
ff=$(first_frame "$t0"); sleep 4
adb exec-out screencap -p > out/comparatif/tvplayerone.png
cpu=$(sample "$APP"); m=$(mem "$APP")
wait $INS
report "TVPlayer_One" "$ff" "$cpu" "$m"
adb logcat -d -s System.out:I | grep "BENDITV" | sed 's/^.*BENDITV/BENDITV/'

# ---------------- VLC
if [ -f out/vlc.apk ]; then
  adb install out/vlc.apk >/dev/null && echo "VLC installé"
  # Premier lancement (écran d'accueil de VLC), puis mesure à froid.
  adb shell am start -a android.intent.action.VIEW -d "$URL" -t "video/*" -n org.videolan.vlc/.gui.video.VideoPlayerActivity >/dev/null; sleep 15
  adb shell am force-stop org.videolan.vlc; sleep 3
  t0=$(date +%s%3N)
  adb shell am start -a android.intent.action.VIEW -d "$URL" -t "video/*" -n org.videolan.vlc/.gui.video.VideoPlayerActivity >/dev/null
  ff=$(first_frame "$t0"); sleep 4
  adb exec-out screencap -p > out/comparatif/vlc.png
  cpu=$(sample org.videolan.vlc); m=$(mem org.videolan.vlc)
  report "VLC" "$ff" "$cpu" "$m"
  adb shell am force-stop org.videolan.vlc
fi

# ---------------- Kodi
if [ -f out/kodi.apk ]; then
  adb install out/kodi.apk >/dev/null && echo "Kodi installé"
  adb shell monkey -p org.xbmc.kodi -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1; sleep 90
  adb exec-out screencap -p > out/comparatif/kodi-premier-lancement.png
  adb shell am force-stop org.xbmc.kodi; sleep 3
  t0=$(date +%s%3N)
  adb shell am start -a android.intent.action.VIEW -d "$URL" -t "video/*" -p org.xbmc.kodi >/dev/null
  ff=$(first_frame "$t0"); sleep 4
  adb exec-out screencap -p > out/comparatif/kodi.png
  cpu=$(sample org.xbmc.kodi); m=$(mem org.xbmc.kodi)
  report "Kodi" "$ff" "$cpu" "$m"
fi
kill $SRV 2>/dev/null || true
