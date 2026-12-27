#!/usr/bin/env bash
# Deux chaînes HLS de test (a : mire mobile, b : barres et compteur), trois qualités chacune.
set -euo pipefail
OUT="$1"; mkdir -p "$OUT"
for ch in a b; do
  if [ "$ch" = a ]; then SRC="testsrc2=size=1920x1080:rate=25"; else SRC="smptehdbars=size=1920x1080:rate=25,drawtext=text='%{pts}':fontsize=96:x=80:y=80:fontcolor=white"; fi
  mkdir -p "$OUT/$ch"
  for v in "360 640 600k" "720 1280 2500k" "1080 1920 6000k"; do
    set -- $v; H=$1; W=$2; B=$3
    mkdir -p "$OUT/$ch/$H"
    ffmpeg -hide_banner -loglevel error -f lavfi -i "$SRC" -f lavfi -i "sine=frequency=440:sample_rate=48000" -t 90 \
      -vf "scale=$W:$H" -c:v libx264 -preset veryfast -profile:v high -b:v $B -maxrate $B -bufsize $B \
      -g 50 -keyint_min 50 -sc_threshold 0 -c:a aac -b:a 96k -ac 2 \
      -f hls -hls_time 2 -hls_playlist_type vod -hls_segment_filename "$OUT/$ch/$H/s%03d.ts" "$OUT/$ch/$H/index.m3u8"
  done
  cat > "$OUT/$ch/master.m3u8" <<M3U
#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.640028,mp4a.40.2"
360/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,CODECS="avc1.640028,mp4a.40.2"
720/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=6500000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
1080/index.m3u8
M3U
done
