#!/usr/bin/env bash
# Flux de référence LOCAUX et contrôlés pour mesurer le zapping (sur un PC du même réseau).
# Prérequis : ffmpeg et python3.
#
#   ./tools/flux_locaux.sh 192.168.1.20      # IP du PC sur le réseau local
#
# Crée 5 chaînes HLS (H.264 720p, 25 i/s, image clé toutes les 2 s, segments de 2 s)
# et une playlist tools/out/locaux.m3u, puis sert le tout sur http://IP:8000/.
# Dans ZapTV : ajouter la source URL http://IP:8000/locaux.m3u
set -euo pipefail
IP="${1:?Indiquez l'IP du PC, ex. 192.168.1.20}"
OUT="$(cd "$(dirname "$0")" && pwd)/out"
mkdir -p "$OUT"
PIDS=()
cleanup() { kill "${PIDS[@]}" 2>/dev/null || true; }
trap cleanup EXIT

echo "#EXTM3U" > "$OUT/locaux.m3u"
for i in 1 2 3 4 5; do
  mkdir -p "$OUT/c$i"
  ffmpeg -hide_banner -loglevel error -re \
    -f lavfi -i "testsrc2=size=1280x720:rate=25" \
    -f lavfi -i "sine=frequency=$((300 + i * 100)):sample_rate=48000" \
    -c:v libx264 -preset veryfast -tune zerolatency -g 50 -keyint_min 50 -sc_threshold 0 -b:v 2500k \
    -c:a aac -b:a 128k \
    -f hls -hls_time 2 -hls_list_size 6 -hls_flags delete_segments+omit_endlist \
    "$OUT/c$i/index.m3u8" &
  PIDS+=($!)
  echo "#EXTINF:-1 group-title=\"Référence locale\",Locale $i" >> "$OUT/locaux.m3u"
  echo "http://$IP:8000/c$i/index.m3u8" >> "$OUT/locaux.m3u"
done
echo "Flux lancés. Playlist : http://$IP:8000/locaux.m3u  (Ctrl+C pour arrêter)"
python3 -m http.server 8000 --bind 0.0.0.0 --directory "$OUT"
