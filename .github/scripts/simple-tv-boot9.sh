#!/usr/bin/env bash
# Lancement automatique sur émulateur Android TV 9 (API 28), comme la Mi Box S d'origine.
# Ce n'est PAS une Mi Box physique.
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
PASS=0; FAIL=0
ok() { echo "RESULTAT OK : [Android 9] $*"; PASS=$((PASS+1)); }
ko() { echo "RESULTAT ECHEC : [Android 9] $*"; FAIL=$((FAIL+1)); }
check() { if eval "$1"; then ok "$2"; else ko "$2"; fi; }
t() {
  local out
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | head -40
  echo "$out" | grep -q "OK (1 test)"
}
setauto() { adb shell am instrument -w -e auto "$1" -e resume "$2" -e class "ma.laplateforme.benditv.SimpleModeTest#setAuto" "$RUNNER" | tr -d '\r' | grep -E "OK \(|FAIL" || true; }
resumed() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "mResumedActivity|topResumedActivity" || true; }
k() { adb shell input keyevent "$@"; }
perf() { adb logcat -d -s BendiPerf:I | tr -d '\r' | sed 's/^.*BendiPerf: //'; }
wait_frame() { for i in $(seq 1 "${1:-30}"); do perf | grep -q "first_frame_ms" && return 0; sleep 2; done; return 1; }
reboot_wait() {
  adb logcat -c
  adb reboot; sleep 5; adb wait-for-device
  for i in $(seq 1 150); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 2; done
  adb shell svc power stayon true
}

adb shell getprop ro.build.version.release
adb shell svc power stayon true
adb shell mkdir -p /data/local/tmp/shots /data/local/tmp/real
adb install out/cur.apk >/dev/null && ok "version testée (3.4.1) installée" || ko "installation"
adb install out/test-cur.apk >/dev/null
for f in out/real/*.mp4; do adb push "$f" /data/local/tmp/real/ >/dev/null; done
adb shell chmod -R 755 /data/local/tmp/real
t SimpleModeTest#setup && ok "mode Récepteur configuré (7 chaînes, PIN, activé)" || ko "configuration"
adb logcat -c
adb shell am start -W -n "$APP/.ui.home.HomeActivity" | tr -d '\r' | grep TotalTime
wait_frame 20; sleep 3
k DPAD_DOWN; sleep 6
adb shell am force-stop "$APP"

setauto true false
reboot_wait
wait_frame 45
R="$(resumed)"; echo "$R"; perf
check 'perf | grep -q "autostart reason=boot allowed=true" && echo "$R" | grep -q SimpleTvActivity && [ "$(perf | grep first_frame_ms | tail -1 | sed "s/.*ch=\([0-9]*\).*/\1/")" = "2" ]' "au démarrage, sans autorisation particulière : mode Récepteur et dernière chaîne (2), sans aucune touche"
adb shell screencap -p /data/local/tmp/shots/33-demarrage-automatique-android-9.png

adb logcat -c
k BACK; sleep 20
R="$(resumed)"; echo "$R"
check '! echo "$R" | grep -q "ma.laplateforme.benditv" && ! perf | grep -q autostart' "sortie volontaire (Retour) : BendiTV ne se relance pas"

setauto true true
adb logcat -c
adb shell am start -W -n "$APP/.ui.home.HomeActivity" >/dev/null; wait_frame 20
adb logcat -c
k SLEEP; sleep 8; SLEPT=$(perf | grep -c stopped_by_sleep || true)
k WAKEUP; sleep 3
wait_frame 20
R="$(resumed)"; echo "$R"; perf
check '[ "$SLEPT" -ge 1 ] && echo "$R" | grep -q SimpleTvActivity && perf | grep -q first_frame_ms' "veille pendant la lecture puis réveil : la télévision reprend"
perf | grep -q "autostart reason=wake" && echo "INFO : réveil, BendiTV relancée par la reprise après veille" || echo "INFO : réveil, Android a rouvert BendiTV de lui-même"

setauto false false
adb shell am force-stop "$APP"
reboot_wait; sleep 30
R="$(resumed)"; echo "$R"
check '! perf | grep -q autostart && ! echo "$R" | grep -q "ma.laplateforme.benditv"' "option désactivée : la box redémarre normalement sur l'accueil"

adb pull /data/local/tmp/shots/33-demarrage-automatique-android-9.png out/ >/dev/null 2>&1 && \
  { echo "DEBUT_CAPTURE_A9"; base64 -w 100 out/33-demarrage-automatique-android-9.png; echo "FIN_CAPTURE_A9"; } || true
echo "BILAN Android 9 : $PASS vérifications réussies, $FAIL en échec"
exit 0
