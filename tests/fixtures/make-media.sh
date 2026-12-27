#!/bin/sh
# Flux de test synthétiques (mire + bip), générés localement : aucun contenu tiers.
set -e
D=${1:-/tmp/tvp-fx}; mkdir -p "$D"; cd "$D"
enc() { # nom largeur hauteur ips durée débit [options]
  [ -f "$1.ts" ] && return 0
  ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=$2x$3:rate=$4" -f lavfi -i "sine=frequency=880:beep_factor=4:sample_rate=48000" -t "$5" \
    -c:v libx264 -preset veryfast -profile:v high -pix_fmt yuv420p -g $(( $4 * 2 )) -b:v "$6" -maxrate "$6" -bufsize "$6" $7 \
    -c:a aac -b:a 96k -f mpegts "$1.ts"
}
enc sd576 1024 576 25 30 1200k
enc hd720 1280 720 25 30 2500k
enc fhd1080p50 1920 1080 50 30 5000k
enc fhd1080i 1920 1080 25 30 5000k "-flags +ilme+ildct -top 1 -x264opts tff=1"
enc uhd2160 3840 2160 25 20 9000k
[ -f film.mp4 ] || ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=1920x1080:rate=24" -f lavfi -i "sine=frequency=440:sample_rate=48000" -t 60 \
  -c:v libx264 -preset veryfast -pix_fmt yuv420p -g 48 -b:v 3000k -c:a aac -b:a 96k -movflags +faststart film.mp4
ls -la "$D"
