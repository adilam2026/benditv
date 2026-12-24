#!/usr/bin/env bash
# Mode Récepteur (ancien « mode TV simplifié ») sur émulateur Android TV (voir .github/workflows/simple-tv.yml).
# Ce n'est PAS une Mi Box : émulateur Android TV 11 (x86), télécommande simulée par « adb input ».
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
PASS=0; FAIL=0
ok() { echo "RESULTAT OK : $*"; PASS=$((PASS+1)); }
ko() { echo "RESULTAT ECHEC : $*"; FAIL=$((FAIL+1)); }
check() { if eval "$1"; then ok "$2"; else ko "$2"; fi; }
t() {
  local out
  out="$(adb shell am instrument -w -e class "ma.laplateforme.benditv.$1" "$RUNNER" | tr -d '\r')"
  echo "$out" | grep -v "^INSTRUMENTATION_STATUS" | head -60
  echo "$out" | grep -q "OK (1 test)"
}
# Règle la fermeture automatique du menu (relance le processus de l'appli).
timeout_menu() { adb shell am instrument -w -e timeout "$1" -e class "ma.laplateforme.benditv.SimpleModeTest#setTimeout" "$RUNNER" | tr -d '\r' | grep -E "OK \(|FAIL" || true; }
vcode() { adb shell dumpsys package "$APP" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
resumed() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "mResumedActivity|topResumedActivity" || true; }
shot() { adb shell screencap -p "/data/local/tmp/shots/$1.png"; echo "capture $1"; }
k() { adb shell input keyevent "$@"; }
perf() { adb logcat -d -s BendiPerf:I | tr -d '\r' | sed 's/^.*BendiPerf: //'; }
plays() { perf | grep -c "^play " || true; }
lastplay() { perf | grep "^play " | tail -1 | sed 's/.*ch=\([0-9]*\).*/\1/'; }
lastframe() { perf | grep -E "first_frame_ms" | tail -1 | sed 's/.*ch=\([0-9]*\).*/\1/'; }
start_app() { adb logcat -c; adb shell am start -W -n "$APP/.ui.home.HomeActivity" | tr -d '\r' | grep -E "TotalTime|WaitTime" || true; sleep "${1:-7}"; }
setauto() { adb shell am instrument -w -e auto "$1" -e resume "$2" -e class "ma.laplateforme.benditv.SimpleModeTest#setAuto" "$RUNNER" | tr -d '\r' | grep -E "OK \(|FAIL" || true; }
pss() { adb shell dumpsys meminfo "$APP" | tr -d '\r' | grep -m1 "TOTAL" | awk '{print $2}'; }

adb shell getprop ro.build.version.release
adb shell getprop ro.build.characteristics
adb shell wm size
if adb root >/dev/null 2>&1; then
  sleep 3; adb wait-for-device
  adb shell "setprop persist.sys.locale fr-FR; setprop ctl.restart zygote" || true
  sleep 10; adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
  sleep 8
fi
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell mkdir -p /data/local/tmp/shots /data/local/tmp/real
adb shell chmod 777 /data/local/tmp/shots

echo "=== 1. Mise à jour 3.3.1 -> 3.4.0"
adb install out/prev.apk >/dev/null && ok "3.3.1 installée (versionCode $(vcode))" || ko "installation de la 3.3.1"
adb install out/test-prev.apk >/dev/null
t UpgradeTest#seed && ok "3.3.1 : playlist de test, favori et position de reprise enregistrés" || ko "préparation sur la 3.3.1"

echo "=== 2. Par défaut : mode complet"
start_app 8
R="$(resumed)"; echo "$R"
check 'echo "$R" | grep -q HomeActivity' "mode Récepteur désactivé par défaut : BendiTV s'ouvre normalement"
adb shell am force-stop "$APP"

# Mode Récepteur configuré sur la 3.3.1 (7 chaînes, PIN, lancement au démarrage et reprise après veille), puis mise à jour.
for f in out/real/*.mp4; do adb push "$f" /data/local/tmp/real/ >/dev/null; done
adb shell chmod -R 755 /data/local/tmp/real
t SimpleModeTest#setup >/dev/null && setauto true true >/dev/null && echo "3.3 : mode Récepteur configuré" || echo "3.3 : configuration du mode Récepteur incomplète"
adb shell am force-stop "$APP"
adb install -r out/cur.apk >/dev/null && ok "3.4.0 installée par-dessus la 3.3.1" || ko "mise à jour vers la 3.4.0"
check '[ "$(vcode)" = "11" ]' "versionCode 11 après la mise à jour (même identifiant, même clé)"
adb install -r out/test-cur.apk >/dev/null
t UpgradeTest#verify && ok "après mise à jour : playlist, favori et position de reprise conservés" || ko "données conservées après mise à jour"
t SimpleModeTest#receiverKept && ok "après mise à jour : mode Récepteur, 7 chaînes et numéros, lancement au démarrage, reprise après veille et PIN conservés" || ko "mode Récepteur conservé après mise à jour"
adb shell pm clear "$APP" >/dev/null
t UpgradeTest#seed >/dev/null || true

echo "=== 3. Configuration (sélection sur 2 playlists, PIN administrateur, activation)"
t SimpleModeTest#setup && ok "sélection de 7 chaînes sur 2 playlists, PIN haché, mode activé" || ko "configuration"

echo "=== 4. Démarrage direct"
# Sur cet émulateur, chaque touche simulée met plusieurs secondes à arriver : menu laissé ouvert 30 s pour les étapes 4-5,
# puis remis à 8 s (valeur par défaut) pour vérifier la fermeture automatique à l'étape 6.
timeout_menu 30
adb shell am force-stop "$APP"
start_app 8
R="$(resumed)"; echo "$R"; perf
check 'echo "$R" | grep -q SimpleTvActivity' "lancement : plein écran du mode Récepteur, sans écran intermédiaire"
check '[ "$(lastframe)" = "1" ]' "première utilisation : première chaîne de la sélection affichée"
shot 01-plein-ecran

echo "=== 5. Menu latéral et télécommande"
adb shell "screenrecord --time-limit 50 --bit-rate 4000000 /sdcard/demo.mp4" &
REC=$!
sleep 2
k DPAD_CENTER
# Les touches simulées arrivent parfois avec du retard sur l'émulateur : on attend que le menu soit vraiment ouvert.
for i in $(seq 1 25); do perf | grep -q "menu_open_ms" && break; sleep 0.4; done
sleep 0.8; shot 02-menu-sur-la-video
P0=$(plays)
k DPAD_DOWN; sleep 0.8; k DPAD_DOWN; sleep 2; shot 03-focus-different-de-la-chaine-en-cours
check '[ "$(plays)" = "$P0" ]' "menu ouvert : ▲ ▼ déplacent la sélection sans changer de chaîne"
k DPAD_CENTER; sleep 3.5; shot 04-autre-chaine-menu-reste-ouvert
check '[ "$(lastplay)" = "3" ] && ! perf | grep -q "menu_closed"' "OK sur une autre chaîne : elle se lance, le menu reste ouvert"
k DPAD_CENTER; sleep 1.2
check 'perf | grep -q "menu_closed reason=ok"' "OK sur la chaîne en cours : le menu se ferme"
shot 05-plein-ecran-sans-menu
k DPAD_DOWN; sleep 0.9; shot 06-bandeau-de-zapping
check '[ "$(lastplay)" = "4" ]' "menu fermé : ▼ passe à la chaîne suivante"
sleep 3; k DPAD_UP; sleep 3
check '[ "$(lastplay)" = "3" ]' "menu fermé : ▲ revient à la chaîne précédente"
k DPAD_CENTER; sleep 1.2; k DPAD_DOWN; sleep 0.5; k DPAD_DOWN; sleep 0.5; k DPAD_CENTER; sleep 3; k DPAD_CENTER; sleep 4
wait "$REC" 2>/dev/null || true
perf | grep menu_open_ms

echo "=== 6. Fermeture automatique (8 s par défaut)"
adb shell am force-stop "$APP"
timeout_menu 8
start_app 8
adb logcat -c
k DPAD_CENTER; sleep 14
adb logcat -d -v epoch -s BendiPerf:I | tr -d '\r' | grep -E "menu_open_ms|menu_closed"
T0=$(adb logcat -d -v epoch -s BendiPerf:I | tr -d '\r' | grep -m1 "menu_open_ms" | awk '{print $1}')
T1=$(adb logcat -d -v epoch -s BendiPerf:I | tr -d '\r' | grep -m1 "menu_closed reason=timeout" | awk '{print $1}')
DT=$(awk -v a="$T0" -v b="$T1" 'BEGIN{ if (a=="" || b=="") print -1; else printf "%.1f", b-a }')
echo "MESURE fermeture automatique : ${DT} s après l'ouverture du menu"
check 'awk -v d="$DT" "BEGIN{exit !(d>=7.5 && d<=9)}"' "menu fermé automatiquement 8 s après son ouverture (mesuré : ${DT} s)"

echo "=== 7. Touches CH+ / CH− et chiffres"
adb logcat -c
k CHANNEL_UP; sleep 2; A=$(lastplay); k CHANNEL_DOWN; sleep 2; B=$(lastplay)
echo "CH+ -> $A, CH- -> $B"
check '[ -n "$A" ] && [ -n "$B" ] && [ "$A" != "$B" ]' "CH+ et CH− changent de chaîne"
k KEYCODE_2; sleep 4
check '[ "$(lastplay)" = "2" ]' "touche 2 : chaîne n° 2"
k KEYCODE_7; sleep 10; shot 07-chaine-indisponible
check '[ "$(lastplay)" = "7" ] && perf | grep -q "issue ch=7"' "chaîne hors service : message affiché, sans plantage"
k DPAD_DOWN; sleep 3
check '[ "$(lastplay)" = "1" ]' "depuis la chaîne en panne, ▼ zappe (retour à la n° 1, liste en boucle)"

echo "=== 8. Touche maintenue : un seul changement"
sleep 2; P0=$(plays)
adb shell input keyevent --longpress DPAD_DOWN; sleep 2
echo "changements pour un appui long : $(( $(plays) - P0 ))"
check '[ $(( $(plays) - P0 )) -eq 1 ]' "▼ maintenu : un seul changement de chaîne (pas de rafale)"

echo "=== 9. 100 changements de chaîne"
PID0="$(adb shell pidof $APP | tr -d '\r')"
M0=$(pss); echo "mémoire avant (PSS, Ko) : $M0"
adb logcat -c
for i in $(seq 1 100); do k DPAD_DOWN; sleep 1.4; done
sleep 4
M1=$(pss); echo "mémoire après (PSS, Ko) : $M1"
PID1="$(adb shell pidof $APP | tr -d '\r')"
check '[ -n "$PID1" ] && [ "$PID0" = "$PID1" ]' "100 changements de chaîne sans plantage ni redémarrage de l'appli"
perf | grep zap_first_frame_ms | sed 's/.*zap_first_frame_ms=\([0-9]*\).*/\1/' | sort -n > /tmp/zaps.txt
N=$(wc -l < /tmp/zaps.txt)
if [ "$N" -gt 0 ]; then
  MED=$(awk '{a[NR]=$1} END{print a[int((NR+1)/2)]}' /tmp/zaps.txt)
  P90=$(awk '{a[NR]=$1} END{i=int(NR*0.9); if(i<1)i=1; print a[i]}' /tmp/zaps.txt)
  MAX=$(tail -1 /tmp/zaps.txt); MIN=$(head -1 /tmp/zaps.txt)
  echo "MESURE zapping : $N images affichées, médiane ${MED} ms, 90 % sous ${P90} ms, min ${MIN} ms, max ${MAX} ms"
fi
echo "MESURE mémoire PSS : avant ${M0} Ko, après ${M1} Ko"
EXPECT=$(lastframe); echo "dernière chaîne affichée : $EXPECT"

echo "=== 10. Retour"
adb logcat -c
k DPAD_CENTER; sleep 1.2; k BACK; sleep 1.5
check 'perf | grep -q "menu_closed reason=back" && resumed | grep -q SimpleTvActivity' "menu ouvert : Retour ferme le menu sans quitter"
k BACK; sleep 2.5
check '! resumed | grep -q "ma.laplateforme.benditv"' "menu fermé : Retour quitte BendiTV"

echo "=== 11. Persistance"
start_app 8
check 'resumed | grep -q SimpleTvActivity && [ "$(lastframe)" = "$EXPECT" ]' "relance : mode Récepteur et dernière chaîne regardée ($EXPECT)"
perf | grep launch
adb shell am force-stop "$APP"; start_app 8
check 'resumed | grep -q SimpleTvActivity && [ "$(lastframe)" = "$EXPECT" ]' "après arrêt forcé : même chaîne ($EXPECT)"
perf | grep launch
adb install -r out/cur.apk >/dev/null; start_app 8
check 'resumed | grep -q SimpleTvActivity && [ "$(lastframe)" = "$EXPECT" ]' "après réinstallation de l'APK par-dessus : réglages et chaîne conservés"
adb reboot; sleep 5; adb wait-for-device
for i in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 2; done
sleep 15
adb shell svc power stayon true; adb shell input keyevent WAKEUP
start_app 5
for i in $(seq 1 20); do perf | grep -q first_frame_ms && break; sleep 2; done
resumed; perf
check 'resumed | grep -q SimpleTvActivity && [ "$(lastframe)" = "$EXPECT" ]' "après redémarrage complet de l'émulateur : mode Récepteur et même chaîne"
perf | grep launch
adb shell am force-stop "$APP"

echo "=== 12. Accès administrateur (flèche gauche, cadenas, PIN, session administrateur)"
t SimpleModeTest#admin && ok "◀ pendant la lecture : fenêtre « Mode Récepteur » sans coupure ; « Continuer la TV » par défaut ; Retour annule ; ◀ répété = une seule fenêtre ; PIN aux chiffres sans zapping ; PIN faux ; bon PIN aux chiffres et au pavé virtuel ; « Revenir à la télévision » par défaut" || ko "accès administrateur par la flèche gauche"
adb shell am force-stop "$APP"
t SimpleModeTest#adminLock && ok "cadenas : ◀ depuis la liste, ▶ ou ▼ pour revenir, hors de la liste, OK puis même PIN" || ko "cadenas de l'en-tête"
adb shell am force-stop "$APP"
t SimpleModeTest#adminSettings && ok "réglages : modification, coupure Internet et veille sans retour forcé ; session conservée en veille ; fin de session au retour volontaire" || ko "session administrateur dans les réglages"
adb shell am force-stop "$APP"
t SimpleModeTest#adminWithoutVideo && ok "accès administrateur avec une chaîne indisponible et sans Internet" || ko "accès administrateur sans vidéo"
adb shell am force-stop "$APP"
t SimpleModeTest#adminFullMode && ok "mode complet temporaire : changement d'écran, coupure Internet, veille sans boucle de retour ; « Revenir au mode Récepteur »" || ko "mode complet temporaire"
adb shell am force-stop "$APP"; start_app 8
check 'resumed | grep -q SimpleTvActivity' "BendiTV fermée puis relancée : la session administrateur est terminée, retour au mode Récepteur"
adb shell am force-stop "$APP"
t SimpleModeTest#creationScreens && ok "création du PIN : PIN trop simple refusé" || ko "écran de création du PIN"
adb shell am force-stop "$APP"
t SimpleModeTest#lockout && ok "5 PIN faux : attente de 30 s, bon PIN refusé pendant l'attente" || ko "attente après PIN faux"
adb shell am force-stop "$APP"
t SimpleModeTest#lockoutAfterRestart && ok "attente conservée après arrêt forcé ; code de récupération puis bon PIN acceptés" || ko "attente après redémarrage et récupération"
adb shell am force-stop "$APP"
t SimpleModeTest#noChannels && ok "aucune chaîne : message « Aucune chaîne disponible. Contactez votre administrateur. », accès administrateur par ◀ et par le cadenas" || ko "aucune chaîne"
adb shell am force-stop "$APP"

echo "=== 13. Accès direct par numéro"
t SimpleModeTest#numbers && ok "numéros : 2, 12, 104, 1 + OK, numéros inconnus ou hors sélection, touche maintenue, numéros conservés après actualisation, réglages protégés par le PIN" || ko "accès direct par numéro"
adb logcat -d -s BendiPerf:I | tr -d '\r' | grep -E "digits|play " | tail -30
adb logcat -d -s System.out:I | tr -d '\r' | grep "BENDITV-SIMPLE RESULTAT" | sed 's/^.*BENDITV-SIMPLE //'
adb shell am force-stop "$APP"

echo "=== 14. Lancement automatique au démarrage et reprise après veille (Android TV 11)"
OVL() { adb shell appops get "$APP" SYSTEM_ALERT_WINDOW | tr -d '\r'; }
reboot_wait() {
  adb logcat -c
  adb reboot; sleep 5; adb wait-for-device
  for i in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 2; done
  adb shell svc power stayon true
}
wait_frame() { for i in $(seq 1 "${1:-30}"); do perf | grep -q "first_frame_ms" && return 0; sleep 2; done; return 1; }
adb shell am force-stop "$APP"
# Dernière chaîne regardée avant les redémarrages (celle que BendiTV doit rouvrir seule).
start_app 10; EXPECT=$(lastframe); echo "dernière chaîne regardée : $EXPECT"
adb shell am force-stop "$APP"
setauto true false
adb shell appops set "$APP" SYSTEM_ALERT_WINDOW default
echo "autorisation « par-dessus les autres applis » : $(OVL)"
reboot_wait; sleep 25
R="$(resumed)"; echo "$R"; perf
check 'perf | grep -q "autostart reason=boot allowed=false" && ! echo "$R" | grep -q "ma.laplateforme.benditv"' "Android 11 sans l'autorisation : BendiTV ne force pas l'ouverture, la box démarre sur l'accueil"
adb shell appops set "$APP" SYSTEM_ALERT_WINDOW allow
adb shell appops write-settings   # Android n'écrit les autorisations sur disque qu'après un délai : on force l'écriture avant le redémarrage
echo "autorisation accordée : $(OVL)"
reboot_wait
T0=$(date +%s); wait_frame 40; T1=$(date +%s)
R="$(resumed)"; echo "$R"; perf
echo "ro.config.low_ram=$(adb shell getprop ro.config.low_ram | tr -d '\r') ; $(OVL)"
adb shell dumpsys package "$APP" | tr -d '\r' | grep -i "SYSTEM_ALERT_WINDOW" | head -3
if perf | grep -q "autostart reason=boot allowed=false.*lowRam=true"; then
  echo "INFO : cet émulateur Android TV 11 est une version allégée d'Android (faible mémoire) : Android y interdit l'autorisation « par-dessus les autres applications », donc l'ouverture au démarrage. Test non concluant ici, à vérifier sur la Mi Box."
else
  check 'perf | grep -q "autostart reason=boot allowed=true" && echo "$R" | grep -q SimpleTvActivity && [ "$(lastframe)" = "$EXPECT" ]' "Android 11 avec l'autorisation : au démarrage, mode Récepteur et dernière chaîne ($EXPECT), sans aucune touche"
  echo "MESURE démarrage automatique : image affichée $((T1-T0)) s après la fin du démarrage d'Android (au plus)"
fi
shot 31-demarrage-automatique

adb logcat -c
k BACK; sleep 20
R="$(resumed)"; echo "$R"
check '! echo "$R" | grep -q "ma.laplateforme.benditv" && ! perf | grep -q "autostart"' "sortie volontaire (Retour) : BendiTV ne se relance pas"

setauto true true
start_app 8; wait_frame 15
adb logcat -c
k HOME; sleep 3; k SLEEP; sleep 6; k WAKEUP; sleep 12
R="$(resumed)"; echo "$R"; perf
check '! echo "$R" | grep -q "ma.laplateforme.benditv" && ! perf | grep -q "autostart"' "retour à l'accueil puis veille et réveil : BendiTV ne se relance pas"

start_app 8; wait_frame 15
adb logcat -c
k SLEEP; sleep 8
perf
SLEPT=$(perf | grep -c "stopped_by_sleep" || true)
k WAKEUP; sleep 3; adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
wait_frame 20
R="$(resumed)"; echo "$R"; perf
check '[ "$SLEPT" -ge 1 ] && echo "$R" | grep -q SimpleTvActivity && perf | grep -q first_frame_ms' "veille pendant la lecture puis réveil : la télévision reprend sur la même chaîne"
perf | grep -q "autostart reason=wake" && echo "INFO : réveil, BendiTV relancée par la reprise après veille" || echo "INFO : réveil, Android a rouvert BendiTV de lui-même"

adb install -r out/cur.apk >/dev/null
t SimpleModeTest#prefsKept && ok "après mise à jour de l'APK : lancement automatique, reprise après veille et numéros personnalisés conservés" || ko "réglages conservés après mise à jour de l'APK"
adb shell am force-stop "$APP"

# Réseau absent au lancement puis rétabli
adb shell svc wifi disable; adb shell svc data disable; sleep 6
start_app 10
NET=$(perf | grep -c "kind=NETWORK" || true)
shot 32-connexion-indisponible
adb shell svc wifi enable; adb shell svc data enable
if [ "$NET" -ge 1 ]; then
  adb logcat -c; wait_frame 30
  check 'perf | grep -q first_frame_ms' "réseau absent au lancement : message « Connexion Internet indisponible. Reconnexion en cours… », puis reprise seule quand le réseau revient"
else
  echo "INFO : le réseau de l'émulateur n'a pas pu être coupé : test du réseau absent non réalisé ici"
fi
sleep 5
adb shell am force-stop "$APP"

setauto false false
reboot_wait; sleep 25
R="$(resumed)"; echo "$R"
check '! perf | grep -q "autostart" && ! echo "$R" | grep -q "ma.laplateforme.benditv"' "option désactivée : la box redémarre normalement sur l'accueil"
adb shell am force-stop "$APP"

t SimpleModeTest#disable && ok "désactivation : « Annuler » par défaut, puis confirmation ; lancement au démarrage coupé ; chaînes, ordre et numéros conservés" || ko "désactivation"
adb shell am force-stop "$APP"; start_app 8
resumed
check 'resumed | grep -qE "HomeActivity|PlaylistPickerActivity"' "après désactivation : BendiTV s'ouvre en mode complet (accueil ou choix de playlist)"
adb shell am force-stop "$APP"
reboot_wait; sleep 25
R="$(resumed)"; echo "$R"
check '! perf | grep -q "autostart" && ! echo "$R" | grep -q "ma.laplateforme.benditv"' "après désactivation : la box redémarre normalement sur l'accueil Android TV (aucun lancement automatique)"

adb logcat -d -s System.out:I | tr -d '\r' | grep "BENDITV-SIMPLE" | sed 's/^.*BENDITV-SIMPLE/BENDITV-SIMPLE/' > out/journal.txt || true
cat out/journal.txt
mkdir -p out/shots
adb pull /data/local/tmp/shots out/shots >/dev/null
adb pull /sdcard/demo.mp4 out/demo.mp4 >/dev/null 2>&1 || echo "vidéo de démonstration non enregistrée"
echo "BILAN : $PASS vérifications réussies, $FAIL en échec"
exit 0
